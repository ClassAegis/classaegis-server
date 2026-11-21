package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.Json;
import tools.jackson.databind.json.JsonMapper;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** 离线恢复入口：只接受已经迁移、所有业务表为空的独立数据库。不会启动SP。 */
public final class BackupRestoreTool {
    private BackupRestoreTool() {}
    public static void prepare(Map<String,String> env) {
        org.flywaydb.core.Flyway.configure().dataSource(required(env,"SP_RESTORE_DB_URL"),required(env,"SP_RESTORE_DB_USER"),env.getOrDefault("SP_RESTORE_DB_PASSWORD","")).load().migrate();
        System.out.println("Restore target migrations applied; SP has not been started.");
    }
    public static void run(Map<String,String> env) throws Exception {
        String url=required(env,"SP_RESTORE_DB_URL"); if(!url.startsWith("jdbc:mysql://"))throw new IllegalArgumentException("MySQL URL required");
        Path file=Path.of(required(env,"SP_RESTORE_FILE"));byte[] key=BackupArchive.key(Path.of(required(env,"SP_BACKUP_KEY_FILE")));
        var json=new Json(new JsonMapper());
        var manifest=BackupArchive.read(file,key,json,(table,columns,values)->{}); // 写入前完整认证
        try(var c=DriverManager.getConnection(url,required(env,"SP_RESTORE_DB_USER"),env.getOrDefault("SP_RESTORE_DB_PASSWORD",""))) {
            if(!manifest.migrations().equals(json.mapper.valueToTree(BackupArchive.migrations(c))))throw new IllegalStateException("target schema/checksums differ; migrate an empty target with the same release first");
            c.setAutoCommit(false);
            try {
                for(String table:BackupArchive.TABLES)try(var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM `"+table+"`")){r.next();if(r.getLong(1)!=0)throw new IllegalStateException("restore target must have empty business tables: "+table);}
                BackupArchive.read(file,key,json,(table,columns,values)->{
                    // active_school是生成列，必须让MySQL自行计算。
                    List<Integer> indexes=new ArrayList<>();List<String> actual=new ArrayList<>();for(int i=0;i<columns.size();i++)if(!columns.get(i).equals("active_school")){indexes.add(i);actual.add("`"+columns.get(i)+"`");}
                    String sql="INSERT INTO `"+table+"` ("+String.join(",",actual)+") VALUES ("+String.join(",",Collections.nCopies(actual.size(),"?"))+")";
                    try(var s=c.prepareStatement(sql)){for(int i=0;i<indexes.size();i++)s.setString(i+1,values.get(indexes.get(i)));s.executeUpdate();}
                });
                try(var s=c.createStatement()){s.executeUpdate("UPDATE local_backup SET state='FAILED',error_code='E_RESTORED_WITHOUT_ARCHIVE' WHERE state IN ('QUEUED','RUNNING','COMPLETED')");s.executeUpdate("UPDATE storage_policy SET backup_enabled=FALSE,next_backup_at=NULL");}
                c.commit(); System.out.println("Restored "+manifest.rows()+" rows for school "+manifest.schoolCode()+". Keep the original SP offline before starting the restored instance.");
            } catch(Exception e){c.rollback();throw e;}
        }
    }
    private static String required(Map<String,String> env,String name){var v=env.get(name);if(v==null||v.isBlank())throw new IllegalArgumentException(name+" required");return v;}
}
