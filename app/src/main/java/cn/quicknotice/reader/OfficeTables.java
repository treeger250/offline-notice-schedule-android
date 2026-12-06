package cn.quicknotice.reader;

import org.w3c.dom.*;
import org.xml.sax.SAXException;
import javax.xml.parsers.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.*;

/** Read Office tables, preserving cell addresses and merge anchors. */
final class OfficeTables {
    final String name;
    final List<Grid> sheets = new ArrayList<>();
    final List<String> paragraphs = new ArrayList<>();
    boolean word, date1904;
    private int xmlBytes;

    static final class Grid {
        final String name;
        final TreeMap<Integer, TreeMap<Integer,String>> rows = new TreeMap<>();
        final List<int[]> merges = new ArrayList<>();
        Grid(String name) { this.name = name; }
        void put(int r,int c,String value) {
            if (value.trim().isEmpty()) return;
            if (!rows.containsKey(r)) rows.put(r,new TreeMap<>());
            rows.get(r).put(c,value.trim());
        }
        int[] anchor(int r,int c) {
            for(int[] m:merges) if(r>=m[0] && c>=m[1] && r<=m[2] && c<=m[3])
                return new int[]{m[0],m[1]};
            return new int[]{r,c};
        }
        String at(int r,int c) {
            int[] a=anchor(r,c);
            Map<Integer,String> row=rows.get(a[0]);
            return row==null || row.get(a[1])==null ? "" : row.get(a[1]);
        }
        String ref(int r,int c) {
            int[] a=anchor(r,c);
            String col="";
            for(int n=a[1];n>0;n=(n-1)/26) col=(char)('A'+(n-1)%26)+col;
            return name+"!"+col+a[0];
        }
    }
    OfficeTables(File file,String name) throws Exception {
        this.name=name;
        try(InputStream in=new FileInputStream(file)){
            byte[] ole={(byte)0xd0,(byte)0xcf,0x11,(byte)0xe0,(byte)0xa1,(byte)0xb1,0x1a,(byte)0xe1};
            boolean legacy=true;
            for(byte b:ole)if(in.read()!=(b&0xff)){legacy=false;break;}
            if(legacy){readLegacyExcel(file);return;}
        }
        try(ZipFile zip=new ZipFile(file)) {
            word=zip.getEntry("word/document.xml")!=null;
            if(word) readWord(xml(zip,"word/document.xml"));
            else readExcel(zip);
        }
    }
    private void readLegacyExcel(File file) throws Exception {
        SimpleDateFormat date=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);
        SimpleDateFormat time=new SimpleDateFormat("HH:mm",Locale.ROOT);
        date.setTimeZone(TimeZone.getTimeZone("UTC"));
        time.setTimeZone(TimeZone.getTimeZone("UTC"));
        jxl.WorkbookSettings settings=new jxl.WorkbookSettings();
        settings.setSuppressWarnings(true);
        jxl.Workbook book=jxl.Workbook.getWorkbook(file,settings);
        try {
            for(jxl.Sheet sheet:book.getSheets()){
                Grid grid=new Grid(sheet.getName());
                sheets.add(grid);
                for(jxl.Range range:sheet.getMergedCells()){
                    jxl.Cell a=range.getTopLeft(), b=range.getBottomRight();
                    grid.merges.add(new int[]{a.getRow()+1,a.getColumn()+1,b.getRow()+1,b.getColumn()+1});
                }
                for(int r=0;r<sheet.getRows();r++)for(jxl.Cell cell:sheet.getRow(r)){
                    String value=cell.getContents();
                    if(cell instanceof jxl.DateCell && cell.getType()!=jxl.CellType.FORMULA_ERROR){
                        jxl.DateCell dateCell=(jxl.DateCell)cell;
                        value=(dateCell.isTime()?time:date).format(dateCell.getDate());
                    }
                    grid.put(r+1,cell.getColumn()+1,value);
                }
            }
        } finally {book.close();}
    }
    private Document xml(ZipFile zip,String path) throws Exception {
        ZipEntry entry=zip.getEntry(path);
        if(entry==null) throw new IOException("Office 文件缺少 "+path);
        try(InputStream in=zip.getInputStream(entry); ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192]; int n;
            while((n=in.read(buf))!=-1){
                xmlBytes+=n;
                if(xmlBytes>12*1024*1024) throw new IOException("表格过大，请按批次拆分。");
                out.write(buf,0,n);
            }
            byte[] data=out.toByteArray();
            String probe=new String(data,"ISO-8859-1").replace("\u0000","");
            if(probe.contains("<!DOCTYPE") || probe.contains("<!ENTITY")) throw new IOException("不支持此 XML 声明。");
            DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true); f.setExpandEntityReferences(false);
            DocumentBuilder b=f.newDocumentBuilder();
            b.setEntityResolver((pub,sys)->{throw new SAXException("不支持外部引用");});
            return b.parse(new ByteArrayInputStream(data));
        }
    }
    private static List<Element> elements(Node parent,String tag) {
        List<Element> result=new ArrayList<>();
        NodeList nodes=parent instanceof Document ? ((Document)parent).getElementsByTagNameNS("*",tag)
                : ((Element)parent).getElementsByTagNameNS("*",tag);
        for(int i=0;i<nodes.getLength();i++) result.add((Element)nodes.item(i));
        return result;
    }
    private static String text(Element e,String tag) {
        StringBuilder out=new StringBuilder();
        for(Element t:elements(e,tag)) out.append(t.getTextContent());
        return out.toString();
    }
    private static int[] address(String ref) throws IOException {
        int i=0,c=0;
        while(i<ref.length() && ref.charAt(i)>='A' && ref.charAt(i)<='Z') c=c*26+ref.charAt(i++)-'A'+1;
        if(i==0 || c>16384 || i>=ref.length()) throw new IOException("表格坐标无效。");
        return new int[]{Integer.parseInt(ref.substring(i)),c};
    }
    private void readExcel(ZipFile zip) throws Exception {
        List<String> shared=new ArrayList<>();
        if(zip.getEntry("xl/sharedStrings.xml")!=null)
            for(Element si:elements(xml(zip,"xl/sharedStrings.xml"),"si")) shared.add(text(si,"t"));
        Map<String,String> rels=new HashMap<>();
        for(Element rel:elements(xml(zip,"xl/_rels/workbook.xml.rels"),"Relationship"))
            rels.put(rel.getAttribute("Id"),rel.getAttribute("Target"));
        Document workbook=xml(zip,"xl/workbook.xml");
        for(Element pr:elements(workbook,"workbookPr")) date1904=pr.getAttribute("date1904").matches("1|true");
        for(Element sheet:elements(workbook,"sheet")){
            String target=rels.get(sheet.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships","id"));
            if(target==null) throw new IOException("工作表链接缺失。");
            Document doc=xml(zip,target.startsWith("/")?target.substring(1):"xl/"+target);
            Grid g=new Grid(sheet.getAttribute("name")); sheets.add(g);
            for(Element merge:elements(doc,"mergeCell")){
                String[] range=merge.getAttribute("ref").split(":");
                if(range.length!=2) continue;
                int[] a=address(range[0]),b=address(range[1]); g.merges.add(new int[]{a[0],a[1],b[0],b[1]});
            }
            for(Element cell:elements(doc,"c")){
                String type=cell.getAttribute("t");
                String value=text(cell,type.equals("inlineStr")?"t":"v");
                if(value.isEmpty() || type.equals("e")) continue;
                if(type.equals("s")) value=shared.get(Integer.parseInt(value));
                int[] a=address(cell.getAttribute("r")); g.put(a[0],a[1],value);
            }
        }
    }
    private static void wordText(Node n,StringBuilder out) {
        String tag=n.getLocalName();
        if("t".equals(tag)) {out.append(n.getTextContent());return;}
        if("br".equals(tag)||"tab".equals(tag)){out.append('\n');return;}
        if("del".equals(tag))return;
        for(Node c=n.getFirstChild();c!=null;c=c.getNextSibling()) wordText(c,out);
        if("p".equals(tag))out.append('\n');
    }
    private void readWord(Document doc) {
        Element body=elements(doc,"body").get(0);
        for(Node child=body.getFirstChild();child!=null;child=child.getNextSibling()){
            if("p".equals(child.getLocalName())){
                StringBuilder s=new StringBuilder(); wordText(child,s);
                if(!s.toString().trim().isEmpty())paragraphs.add(s.toString().trim());
            } else if("tbl".equals(child.getLocalName())){
                Grid g=new Grid("表"+(sheets.size()+1)); sheets.add(g);
                int r=0;
                for(Element row:elements(child,"tr")){
                    r++;int c=0;
                    for(Element cell:elements(row,"tc")){
                        StringBuilder s=new StringBuilder();wordText(cell,s);g.put(r,++c,s.toString());
                    }
                }
            }
        }
    }
}
