package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.ApiException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import javax.xml.stream.*;

/** 小型OOXML表格交换器：只读第一工作表的文本/数值；不计算公式、不加载外部链接。 */
public final class TimetableWorkbook {
    private TimetableWorkbook() {}
    private static XMLStreamReader xml(byte[] bytes) throws XMLStreamException {
        var factory=XMLInputFactory.newFactory(); factory.setProperty(XMLInputFactory.SUPPORT_DTD,false); factory.setProperty("javax.xml.stream.isSupportingExternalEntities",false);
        return factory.createXMLStreamReader(new ByteArrayInputStream(bytes));
    }
    public static List<List<String>> read(byte[] file) {
        if(file.length>768*1024) throw ApiException.invalid("xlsx文件最大768KiB");
        try {
            Map<String,byte[]> entries=new HashMap<>(); int total=0,count=0;
            try(var zip=new ZipInputStream(new ByteArrayInputStream(file))) {
                for(ZipEntry entry;(entry=zip.getNextEntry())!=null;) {
                    if(++count>100 || entry.getName().contains("..")) throw ApiException.invalid("Excel压缩结构无效");
                    byte[] bytes=zip.readNBytes(10*1024*1024-total+1); total+=bytes.length;
                    if(total>10*1024*1024 || entries.put(entry.getName(),bytes)!=null) throw ApiException.invalid("Excel解压内容过大或条目重复");
                }
            }
            var workbook=entries.get("xl/workbook.xml"); var relationships=entries.get("xl/_rels/workbook.xml.rels"); if(workbook==null || relationships==null) throw ApiException.invalid("只接受xlsx工作簿");
            var w=xml(workbook); String relationshipId=null;
            try { while(w.hasNext()) if(w.next()==XMLStreamConstants.START_ELEMENT && w.getLocalName().equals("sheet")) { relationshipId=w.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships","id"); break; } } finally { w.close(); }
            var rel=xml(relationships); String target=null;
            try { while(rel.hasNext()) if(rel.next()==XMLStreamConstants.START_ELEMENT && rel.getLocalName().equals("Relationship") && Objects.equals(rel.getAttributeValue(null,"Id"),relationshipId) && !"External".equals(rel.getAttributeValue(null,"TargetMode"))) target=rel.getAttributeValue(null,"Target"); } finally { rel.close(); }
            if(target==null || target.contains("..")) throw ApiException.invalid("工作表引用无效");
            String path=target.startsWith("/")?target.substring(1):"xl/"+target; var sheet=entries.get(path); if(sheet==null) throw ApiException.invalid("工作表不存在");
            List<String> shared=new ArrayList<>();
            if(entries.containsKey("xl/sharedStrings.xml")) {
                var s=xml(entries.get("xl/sharedStrings.xml")); StringBuilder text=null;
                try { while(s.hasNext()) { int event=s.next(); if(event==XMLStreamConstants.START_ELEMENT && s.getLocalName().equals("si")) text=new StringBuilder(); else if(event==XMLStreamConstants.START_ELEMENT && s.getLocalName().equals("t") && text!=null) text.append(s.getElementText()); else if(event==XMLStreamConstants.END_ELEMENT && s.getLocalName().equals("si")) { shared.add(text.toString()); text=null; } } } finally { s.close(); }
            }
            List<List<String>> rows=new ArrayList<>(); var s=xml(sheet); List<String> row=null; String type="",value=""; int col=0;
            try {
                while(s.hasNext()) {
                    int event=s.next();
                    if(event==XMLStreamConstants.START_ELEMENT) switch(s.getLocalName()) {
                        case "row" -> { if(rows.size()>=2001) throw ApiException.invalid("Excel最多2000条课程"); row=new ArrayList<>(Collections.nCopies(5,"")); }
                        case "c" -> {
                            String ref=s.getAttributeValue(null,"r"); if(ref==null || !ref.matches("[A-E][1-9][0-9]*")) throw ApiException.invalid("模板只接受A—E五列");
                            col=ref.charAt(0)-'A'; type=Objects.toString(s.getAttributeValue(null,"t"),""); value="";
                        }
                        case "f" -> throw ApiException.invalid("模板不接受公式，请粘贴为值");
                        case "v" -> value=s.getElementText();
                        case "t" -> value+=s.getElementText();
                        default -> { }
                    }
                    else if(event==XMLStreamConstants.END_ELEMENT && s.getLocalName().equals("c")) {
                        if(type.equals("s")) { int index=Integer.parseInt(value); value=shared.get(index); }
                        if(value.length()>256 || row==null) throw ApiException.invalid("单元格过长或结构无效"); row.set(col,value.strip());
                    } else if(event==XMLStreamConstants.END_ELEMENT && s.getLocalName().equals("row")) { rows.add(row); row=null; }
                }
            } finally { s.close(); }
            return rows;
        } catch(ApiException e) { throw e; } catch(Exception e) { throw ApiException.invalid("无法读取xlsx，请使用模板并将公式转为值"); }
    }
    public static byte[] write(List<List<String>> rows) {
        try {
            var output=new ByteArrayOutputStream();
            try(var zip=new ZipOutputStream(output,StandardCharsets.UTF_8)) {
                entry(zip,"[Content_Types].xml","<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>");
                entry(zip,"_rels/.rels","<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
                entry(zip,"xl/workbook.xml","<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"班级课表\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
                entry(zip,"xl/_rels/workbook.xml.rels","<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
                var sheet=new StringBuilder("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>"); int n=0;
                for(var row:rows) { sheet.append("<row r=\"").append(++n).append("\">"); for(int i=0;i<row.size();i++) sheet.append("<c r=\"").append((char)('A'+i)).append(n).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(escape(row.get(i))).append("</t></is></c>"); sheet.append("</row>"); }
                entry(zip,"xl/worksheets/sheet1.xml",sheet.append("</sheetData></worksheet>").toString());
            }
            return output.toByteArray();
        } catch(IOException e) { throw new IllegalStateException(e); }
    }
    private static String escape(String s) { return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;"); }
    private static void entry(ZipOutputStream z,String name,String value) throws IOException { z.putNextEntry(new ZipEntry(name)); z.write(value.getBytes(StandardCharsets.UTF_8)); z.closeEntry(); }
}
