package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.Json;
import tools.jackson.databind.JsonNode;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.sql.*;
import java.util.*;
import java.util.zip.*;

/** 有界内存的加密快照；每64KiB独立认证，末尾空块认证防止截断。密钥不写入归档。 */
public final class BackupArchive {
    private BackupArchive() {}
    public static final List<String> TABLES=List.of("school","sys_user","device_group","campus_place","device","device_asset","device_credential","activation_code","command_task","command_target","command_delivery","command_receipt","audit_log","cloud_binding","cloud_inbox","cloud_outbox","cloud_heartbeat","campus_notification","notification_template","notification_delivery","notification_event","device_configuration","configuration_preview","diagnostic_request","diagnostic_report","control_schedule","timetable_plan","timetable_room","health_issue","health_issue_event","storage_policy","local_backup","feature_policy","feature_request","feature_report","feature_inventory","feature_risk_review","feature_alert","feature_teacher","feature_grant","feature_profile","feature_exit_request","feature_asset","school_calendar","work_order","work_order_event","work_order_photo","preflight_run","control_schedule_run","batch_approval","listening_audio","listening_audio_chunk","device_asset_event","feature_policy_revision","resource_cache_settings","resource_cache_file","resource_cache_chunk","automation_rule","automation_run");
    private static final byte[] MAGIC="CAEBKP01".getBytes(StandardCharsets.US_ASCII);
    public static byte[] key(Path path) throws IOException {
        try { var key=Base64.getDecoder().decode(Files.readString(path).strip()); if(key.length!=32) throw new IOException("backup key must be 32 bytes"); return key; }
        catch(IllegalArgumentException e) { throw new IOException("invalid backup key",e); }
    }
    private static byte[] crypt(int mode,byte[] key,byte[] prefix,int index,byte[] value,boolean end) throws IOException {
        try {
            var cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,ByteBuffer.allocate(12).put(prefix).putInt(index).array()));
            cipher.updateAAD(ByteBuffer.allocate(13).put(MAGIC).putInt(index).put((byte)(end?1:0)).array()); return cipher.doFinal(value);
        } catch(GeneralSecurityException e) { throw new IOException("backup authentication failed",e); }
    }
    private static class EncryptedOutput extends OutputStream {
        final DataOutputStream out; final byte[] key,prefix=new byte[8],buffer=new byte[65536]; int size,index; boolean closed;
        EncryptedOutput(OutputStream out,byte[] key) throws IOException { this.out=new DataOutputStream(out); this.key=key; new SecureRandom().nextBytes(prefix); this.out.write(MAGIC); this.out.write(prefix); }
        public void write(int b) throws IOException { buffer[size++]=(byte)b; if(size==buffer.length) packet(false); }
        public void write(byte[] b,int off,int len) throws IOException { while(len>0) { int n=Math.min(len,buffer.length-size); System.arraycopy(b,off,buffer,size,n); size+=n;off+=n;len-=n;if(size==buffer.length) packet(false); } }
        void packet(boolean end) throws IOException { if(index==Integer.MAX_VALUE) throw new IOException("archive too large"); var data=crypt(Cipher.ENCRYPT_MODE,key,prefix,index++,Arrays.copyOf(buffer,size),end);out.writeInt(data.length);out.write(data);size=0; }
        public void close() throws IOException { if(closed)return;closed=true;try { if(size>0) packet(false); packet(true); } finally { out.close(); } }
    }
    private static class DecryptedInput extends InputStream {
        final DataInputStream in; final byte[] key,prefix; byte[] block=new byte[0]; int pos,index; boolean ended;
        DecryptedInput(InputStream in,byte[] key) throws IOException { this.in=new DataInputStream(in);this.key=key; if(!Arrays.equals(this.in.readNBytes(8),MAGIC)) throw new IOException("invalid archive header"); prefix=this.in.readNBytes(8);if(prefix.length!=8) throw new EOFException(); }
        boolean availableBlock() throws IOException {
            if(pos<block.length) return true; if(ended) return false;
            int length=in.readInt(); if(length<16 || length>65552 || index==Integer.MAX_VALUE) throw new IOException("invalid encrypted packet");
            byte[] bytes=in.readNBytes(length); if(bytes.length!=length) throw new EOFException();
            boolean end=length==16; block=crypt(Cipher.DECRYPT_MODE,key,prefix,index++,bytes,end);pos=0;
            if(end) { ended=true; if(in.read()!=-1) throw new IOException("trailing archive data");return false; } return true;
        }
        public int read() throws IOException { return availableBlock()?block[pos++]&255:-1; }
        public int read(byte[] b,int off,int len) throws IOException { if(len==0)return 0;if(!availableBlock())return -1;int n=Math.min(len,block.length-pos);System.arraycopy(block,pos,b,off,n);pos+=n;return n; }
        public void close() throws IOException { in.close(); }
    }
    private static void line(Writer writer,Json json,Object value) throws IOException { String line=json.write(value);if(line.length()>2*1024*1024)throw new IOException("snapshot row too large");writer.write(line); writer.write('\n'); }
    public static long write(Connection connection,Path file,byte[] key,Json json,String schoolCode) throws Exception {
        return write(connection,file,key,json,schoolCode,1073741824L);
    }
    public static long write(Connection connection,Path file,byte[] key,Json json,String schoolCode,long maxBytes) throws Exception {
        long rows=0;
        OutputStream bounded=new FilterOutputStream(Files.newOutputStream(file,StandardOpenOption.CREATE_NEW)) {
            long size;
            @Override public void write(int b) throws IOException { if(++size>maxBytes)throw new IOException("backup quota exceeded");out.write(b); }
            @Override public void write(byte[] b,int off,int len) throws IOException { if((size+=len)>maxBytes)throw new IOException("backup quota exceeded");out.write(b,off,len); }
        };
        try(var encrypted=new EncryptedOutput(bounded,key); var gzip=new GZIPOutputStream(encrypted); var writer=new BufferedWriter(new OutputStreamWriter(gzip,StandardCharsets.UTF_8))) {
            line(writer,json,Map.of("format",1,"schoolCode",schoolCode,"migrations",migrations(connection),"tables",TABLES));
            for(String table:TABLES) {
                try(var statement=connection.createStatement(ResultSet.TYPE_FORWARD_ONLY,ResultSet.CONCUR_READ_ONLY)) {
                    statement.setFetchSize(Integer.MIN_VALUE); // MySQL流式游标；不一次读入整个表。
                    // 自引用外键必须父节点在前，UUID的聚簇索引顺序不代表层级。
                    String order=table.equals("campus_place")?" ORDER BY CASE kind WHEN 'BUILDING' THEN 0 WHEN 'FLOOR' THEN 1 ELSE 2 END,id":"";
                    try(var result=statement.executeQuery("SELECT * FROM `"+table+"`"+order)) {
                        var meta=result.getMetaData(); List<String> columns=new ArrayList<>();for(int i=1;i<=meta.getColumnCount();i++)columns.add(meta.getColumnName(i));
                        line(writer,json,Map.of("table",table,"columns",columns));
                        while(result.next()) { List<String> values=new ArrayList<>();for(int i=1;i<=columns.size();i++)values.add(result.getString(i));line(writer,json,Map.of("values",values));rows++; }
                    }
                }
            }
            line(writer,json,Map.of("end",true,"rows",rows));
        }
        return rows;
    }
    public static List<Object> migrations(Connection c) throws SQLException {
        List<Object> rows=new ArrayList<>();try(var s=c.createStatement();var r=s.executeQuery("SELECT version,checksum FROM flyway_schema_history WHERE success=TRUE AND version IS NOT NULL ORDER BY installed_rank")) { while(r.next())rows.add(Map.of("version",r.getString(1),"checksum",r.getInt(2))); }return rows;
    }
    @FunctionalInterface public interface RowConsumer { void row(String table,List<String> columns,List<String> values) throws Exception; }
    public record Verification(long rows,String schoolCode,JsonNode migrations) {}
    public static Verification read(Path file,byte[] key,Json json,RowConsumer consumer) throws Exception {
        try(var decrypted=new DecryptedInput(Files.newInputStream(file),key); var gzip=new GZIPInputStream(decrypted);var reader=new BufferedReader(new InputStreamReader(gzip,StandardCharsets.UTF_8))) {
            JsonNode header=json.read(readLine(reader)); if(header.path("format").intValue()!=1 || !header.path("tables").equals(json.mapper.valueToTree(TABLES))) throw new IOException("unsupported archive format");
            long count=0;int tableIndex=-1;String table=null;List<String> columns=List.of(); boolean ended=false;
            for(String raw;(raw=readLine(reader))!=null;) {
                var node=json.read(raw);
                if(node.has("table")) {
                    if(++tableIndex>=TABLES.size() || !TABLES.get(tableIndex).equals(node.path("table").asText())) throw new IOException("table order mismatch");table=TABLES.get(tableIndex);
                    List<String> names=new ArrayList<>();Set<String> unique=new HashSet<>();for(var n:node.path("columns")) { String name=n.asText();if(!name.matches("[a-z_][a-z_0-9]*") || !unique.add(name)) throw new IOException("invalid column");names.add(name); }columns=names;
                } else if(node.has("values")) {
                    if(table==null || !node.path("values").isArray() || node.path("values").size()!=columns.size()) throw new IOException("invalid row");
                    List<String> values=new ArrayList<>();for(var n:node.path("values")) {if(!n.isTextual()&&!n.isNull())throw new IOException("invalid cell");values.add(n.isNull()?null:n.asText());}consumer.row(table,columns,values);count++;
                } else if(node.path("end").asBoolean()) { if(node.path("rows").longValue()!=count || tableIndex!=TABLES.size()-1 || readLine(reader)!=null)throw new IOException("archive count mismatch");ended=true;break; }
                else throw new IOException("invalid archive record");
            }
            if(!ended)throw new IOException("archive truncated");
            // GZIP可能在读取认证结束块之前返回EOF，必须读到底验证尾部。
            if(decrypted.read()!=-1) throw new IOException("unexpected encrypted payload");
            return new Verification(count,header.path("schoolCode").asText(),header.path("migrations"));
        }
    }
    private static String readLine(Reader r) throws IOException {
        var b=new StringBuilder();for(int c;(c=r.read())!=-1;) {if(c=='\n')return b.toString();if(b.length()>=2*1024*1024)throw new IOException("snapshot row too large");b.append((char)c);}return b.isEmpty()?null:b.toString();
    }
    public static String sha256(Path file) throws Exception {var digest=MessageDigest.getInstance("SHA-256");try(var in=Files.newInputStream(file)){byte[] b=new byte[65536];for(int n;(n=in.read(b))!=-1;)digest.update(b,0,n);}return HexFormat.of().formatHex(digest.digest());}
}
