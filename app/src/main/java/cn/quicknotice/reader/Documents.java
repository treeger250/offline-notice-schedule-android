package cn.quicknotice.reader;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.Xml;
import androidx.exifinterface.media.ExifInterface;
import com.google.android.gms.tasks.Tasks;
import com.google.android.gms.tasks.Task;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class Documents {
    static final int TEXT_LIMIT = 500_000;
    interface Progress { void show(String message); }
    final List<Summary.Page> pages = new ArrayList<>();
    File file;
    String kind = "text";
    Summary summary;
    private List<OcrLine> imageLines = Collections.emptyList();
    private int imageWidth, imageHeight;

    static Documents fromText(String s) throws IOException {
        if (s.trim().isEmpty()) throw new IOException("没有读到文字，请重新复制通告。");
        if (s.length() > TEXT_LIMIT) throw new IOException("通告过长，请分段整理（每次最多 50 万字）。");
        Documents d = new Documents();
        d.pages.add(new Summary.Page(1,s,false,""));
        d.summary = Summary.extract(d.pages);
        d.summary.titleFromText(s);
        return d;
    }
    static Documents read(Context ctx, Uri uri, String mime, String name, Progress progress) throws Exception {
        if (!"content".equals(uri.getScheme())) throw new IOException("请通过系统文件选择器重新打开文件。");
        Documents d = new Documents();
        d.file = File.createTempFile("notice-", ".input", ctx.getCacheDir());
        try {
            try (InputStream in = ctx.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(d.file)) {
                if (in == null) throw new IOException("未能打开文件。");
                byte[] buf = new byte[65536]; int n; long total = 0;
                while ((n=in.read(buf)) != -1) {
                    check(); total += n;
                    if (total > 100L*1024*1024) throw new IOException("文件超过 100 MB，请拆分后再试。");
                    out.write(buf,0,n);
                }
            }
            String lower = name.toLowerCase(Locale.ROOT);
            if ("application/pdf".equals(mime) || lower.endsWith(".pdf")) {
                d.kind = "pdf"; d.pdf(ctx,progress);
            } else if (mime.contains("wordprocessingml") || lower.endsWith(".docx")) {
                d.kind = "docx"; d.docx();
            } else if (mime.startsWith("image/") || lower.matches(".*\\.(png|jpe?g|webp|bmp|heic|heif)$")) {
                d.kind = "image"; progress.show("正在识别图片文字…");
                d.pages.add(d.readImage(progress));
            } else if (mime.startsWith("text/") || lower.endsWith(".txt")) {
                StringBuilder s = new StringBuilder();
                try (Reader reader = new InputStreamReader(new FileInputStream(d.file),"UTF-8")) {
                    char[] buf = new char[8192]; int n;
                    while ((n=reader.read(buf)) != -1) {
                        s.append(buf,0,n);
                        if (s.length()>TEXT_LIMIT) throw new IOException("文本过长，请分段整理。");
                    }
                }
                d.pages.add(new Summary.Page(1,s.toString(),false,""));
            } else throw new IOException("请选择 PDF、Word (.docx)、图片或纯文本。");
            check(); d.summary = Summary.extract(d.pages); return d;
        } catch (Exception | Error e) { d.close(); throw e; }
    }
    private static void check() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("操作已取消。");
    }
    void close() { if (file != null) file.delete(); }
    private static TextRecognizer sharedRecognizer;
    private static synchronized TextRecognizer recognizer() {
        if (sharedRecognizer == null)
            sharedRecognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
        return sharedRecognizer;
    }
    static Text recognizeTable(Bitmap bitmap)throws Exception {
        return recognize(recognizer(),bitmap);
    }
    private static Text recognize(TextRecognizer recognizer, Bitmap bitmap) throws Exception {
        check();
        Task<Text> task = recognizer.process(InputImage.fromBitmap(bitmap, 0));
        try {
            return Tasks.await(task);
        } catch (InterruptedException cancelled) {
            // ML Kit still owns the pixels. Let this one request finish before the caller recycles them.
            while (!task.isComplete()) {
                try { Tasks.await(task); }
                catch (InterruptedException again) { /* The task is still using the bitmap. */ }
                catch (ExecutionException finished) { break; }
            }
            Thread.currentThread().interrupt();
            throw cancelled;
        }
    }

    private static final Pattern CLOCK_TOKEN = Pattern.compile(
            "(?<![\\dA-Za-z])([0-9０-９OoIl|]{1,2})\\s*[:：]\\s*([0-9０-９OoIl|]{1,3})(?![\\dA-Za-z])");
    private static final Pattern BROKEN_NUMBER = Pattern.compile(
            "(?:[0-9０-９][OoIl|]|[OoIl|][0-9０-９])[0-9０-９OoIl|]*\\s*(?:年|月|日|号|时|分|点|元|室|级|人)");
    private static boolean uncertainLine(Text.Line line, String value) {
        float confidence = line.getConfidence();
        if (confidence > 0 && confidence < .72f || BROKEN_NUMBER.matcher(value).find()) return true;
        Matcher clock = CLOCK_TOKEN.matcher(value);
        while (clock.find()) {
            String hour = clock.group(1), minute = clock.group(2);
            // Keep the source exactly as recognized. A standalone colon can also introduce a numbered field.
            if (minute.length()!=2 || !hour.matches("[0-9０-９]+") || !minute.matches("[0-9０-９]+")) return true;
            int h = Integer.parseInt(hour), m = Integer.parseInt(minute);
            if (h > 24 || m > 59 || h == 24 && m != 0) return true;
        }
        return value.contains("�");
    }

    private static boolean startsField(String v) {
        return v.matches("^(?:[一二三四五六七八九十0-9]+[、.．）)].*|.{1,8}[：:].*)");
    }

    private static Summary.Page ocr(TextRecognizer r, Bitmap b, int number) throws Exception {
        return ocr(r, b, number, "");
    }
    private static Summary.Page ocr(TextRecognizer r, Bitmap b, int number, String fallbackWarning) throws Exception {
        Bitmap input = trimPaperMargins(b);
        Text result;
        try { result = recognize(r,input); }
        finally { if (input != b) input.recycle(); }
        StringBuilder s = new StringBuilder();
        List<String> low = new ArrayList<>();
        for (Text.TextBlock block : result.getTextBlocks()) {
            for (Text.Line line : block.getLines()) {
                String v = line.getText().trim();
                if (v.isEmpty()) continue;
                if (uncertainLine(line,v)) low.add(v);
                if (s.length()>0 && (startsField(v)
                        || s.charAt(s.length()-1)=='。')) s.append('\n');
                s.append(v);
            }
            s.append('\n');
        }
        String text = s.toString().trim();
        String warning = text.isEmpty() ? "没有识别到文字，请查看原图或使用更清晰的文件。"
                : !fallbackWarning.isEmpty() ? fallbackWarning
                : Math.min(b.getWidth(),b.getHeight()) < 350 ? "文字清晰度可能不足，请核对原图。" : "";
        return new Summary.Page(number,text,true,warning,low);
    }
    // Rendering a scan often leaves a large white border. Keep generous margins around ink.
    private static Bitmap trimPaperMargins(Bitmap b) {
        int w=b.getWidth(), h=b.getHeight(), left=w, top=h, right=-1, bottom=-1;
        int[] row=new int[w];
        for (int y=0;y<h;y+=3) {
            b.getPixels(row,0,w,0,y,w,1);
            for (int x=0;x<w;x+=3) {
                int color=row[x];
                if (Math.min(Color.red(color),Math.min(Color.green(color),Color.blue(color)))<225) {
                    left=Math.min(left,x); right=Math.max(right,x); top=Math.min(top,y); bottom=y;
                }
            }
        }
        if (right<left) return b;
        left=Math.max(0,left-32); top=Math.max(0,top-32);
        right=Math.min(w,right+33); bottom=Math.min(h,bottom+33);
        if ((long)(right-left)*(bottom-top)>.8*w*h) return b;
        return Bitmap.createBitmap(b,left,top,right-left,bottom-top);
    }

    private static final int BAND_HEIGHT = 1600;
    private static final int BAND_OVERLAP = 256;

    private Summary.Page readImage(Progress progress) throws Exception {
        BitmapFactory.Options bounds = imageBounds();
        Matrix orientation = orientation();
        RectF upright = new RectF(0,0,bounds.outWidth,bounds.outHeight);
        orientation.mapRect(upright);
        int width = Math.round(upright.width()), height = Math.round(upright.height());
        String warning = "";
        if (height >= 3000 && height >= 2L * width) {
            // BitmapRegionDecoder addresses the encoded (pre-EXIF) pixel grid.
            orientation.postTranslate(-upright.left,-upright.top);
            Matrix toEncoded = new Matrix();
            orientation.invert(toEncoded);
            BitmapRegionDecoder decoder;
            try { decoder = BitmapRegionDecoder.newInstance(file.getPath(),false); }
            catch (IOException unsupported) { decoder = null; }
            if (decoder != null) {
                try { return readBands(decoder,width,height,orientation,toEncoded,progress); }
                finally { decoder.recycle(); }
            }
            warning = "此格式无法分段解码，已使用整图预览识别，请核对原图。";
        }
        Bitmap b = preview(1);
        try { return ocr(recognizer(),b,1,warning); }
        finally { b.recycle(); }
    }

    private static final class OcrLine {
        final String value;
        final Rect box;
        final int band, block, edgeDistance;
        final float confidence;
        boolean uncertain;
        int textOffset;

        OcrLine(Text.Line line, Rect box, int band, int block, int edgeDistance, boolean estimated) {
            this.value = line.getText().trim();
            this.box = box;
            this.band = band;
            this.block = block;
            this.edgeDistance = edgeDistance;
            this.confidence = line.getConfidence();
            this.uncertain = estimated || uncertainLine(line,value);
        }

        boolean samePosition(OcrLine other) {
            int dy = Math.min(box.bottom,other.box.bottom) - Math.max(box.top,other.box.top);
            int dx = Math.min(box.right,other.box.right) - Math.max(box.left,other.box.left);
            int shortHeight = Math.min(box.height(),other.box.height());
            if (dy <= 0 || dy < .55 * shortHeight || dx <= 0) return false;
            if (dx >= .70 * Math.max(box.width(),other.box.width())) return true;
            return dx >= .85 * Math.min(box.width(),other.box.width())
                    && (value.contains(other.value) || other.value.contains(value));
        }
        boolean nearCut() { return edgeDistance < Math.max(3,box.height()/3); }
    }

    private Summary.Page readBands(BitmapRegionDecoder decoder, int width, int height, Matrix orientation,
                                   Matrix toEncoded, Progress progress) throws Exception {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        // Sampling depends only on width. Increasing screenshot length never shrinks its glyphs.
        while (width > 2304L * options.inSampleSize) options.inSampleSize *= 2;
        long step = (long)(BAND_HEIGHT - BAND_OVERLAP) * options.inSampleSize;
        long bandHeight = (long)BAND_HEIGHT * options.inSampleSize;
        long total = 1 + (Math.max(0, height-bandHeight) + step-1) / step;
        List<OcrLine> lines = new ArrayList<>();
        int previousStart = 0, previousBottom = 0;
        long rawChars = 0;
        TextRecognizer reader = recognizer();
        for (int band=0; band<total; band++) {
            check();
            int top = (int)(band*step);
            int bottom = (int)Math.min(height,top+bandHeight);
            progress.show("正在识别长图第 " + (band+1) + " / " + total + " 段…");
            RectF region = new RectF(0,top,width,bottom);
            toEncoded.mapRect(region);
            Rect encoded = new Rect();
            region.round(encoded);
            Bitmap raw = decoder.decodeRegion(encoded,options);
            if (raw == null) throw new IOException("长图局部读取失败，请检查图片或分段分享。");
            Bitmap tile = raw;
            Text result;
            int tileWidth, tileHeight;
            try {
                if (!orientation.isIdentity()) {
                    tile = Bitmap.createBitmap(raw,0,0,raw.getWidth(),raw.getHeight(),orientation,false);
                    if (tile != raw) raw.recycle();
                }
                if(tile.getWidth()<=1200){
                    Bitmap enlarged=Bitmap.createScaledBitmap(tile,tile.getWidth()*3/2,tile.getHeight()*3/2,true);
                    if(enlarged!=tile){tile.recycle();tile=enlarged;}
                }
                tileWidth = tile.getWidth();
                tileHeight = tile.getHeight();
                result = recognize(reader,tile);
            } finally {
                tile.recycle();
            }
            int previousEnd = lines.size(), blockNo = 0;
            for (Text.TextBlock block : result.getTextBlocks()) {
                int row = 0;
                for (Text.Line line : block.getLines()) {
                    check();
                    Rect box = line.getBoundingBox();
                    boolean estimated = box == null || box.isEmpty();
                    if (estimated) {
                        Rect area = block.getBoundingBox();
                        if (area == null || area.isEmpty()) area = new Rect(0,0,tileWidth,tileHeight);
                        int count = block.getLines().size();
                        box = new Rect(area.left,area.top+row*area.height()/count,area.right,
                                area.top+(row+1)*area.height()/count);
                    }
                    row++;
                    Rect absolute = new Rect(
                            (int)Math.round(box.left*(double)width/tileWidth),
                            top+(int)Math.round(box.top*(double)(bottom-top)/tileHeight),
                            (int)Math.round(box.right*(double)width/tileWidth),
                            top+(int)Math.round(box.bottom*(double)(bottom-top)/tileHeight));
                    int edgeDistance = Math.min(top==0 ? Integer.MAX_VALUE : absolute.top-top,
                            bottom==height ? Integer.MAX_VALUE : bottom-absolute.bottom);
                    OcrLine candidate = new OcrLine(line,absolute,band,blockNo,edgeDistance,estimated);
                    if (candidate.value.isEmpty()) continue;
                    rawChars += candidate.value.length();
                    if (rawChars > 2L*TEXT_LIMIT) throw new IOException("图片文字过多，请分段整理。");
                    int match = -1;
                    if (absolute.top < previousBottom) {
                        for (int i=previousStart; i<previousEnd; i++) {
                            OcrLine prior = lines.get(i);
                            if (prior.band != band && candidate.samePosition(prior)) { match=i; break; }
                        }
                    }
                    if (match < 0) {
                        lines.add(candidate);
                    } else {
                        OcrLine prior = lines.get(match);
                        boolean useNew = prior.nearCut() != candidate.nearCut() ? prior.nearCut()
                                : candidate.confidence > prior.confidence
                                || candidate.confidence == prior.confidence && candidate.edgeDistance > prior.edgeDistance;
                        OcrLine chosen = useNew ? candidate : prior;
                        if (!prior.nearCut() && !candidate.nearCut() && !prior.value.equals(candidate.value)) {
                            chosen.uncertain = true;
                        }
                        lines.set(match,chosen);
                    }
                }
                blockNo++;
            }
            previousStart = previousEnd;
            previousBottom = bottom;
        }
        Collections.sort(lines,(a,b)->{
            int vertical=Integer.compare(a.box.top,b.box.top);
            return vertical==0 ? Integer.compare(a.box.left,b.box.left) : vertical;
        });
        imageLines = lines;
        imageWidth = width;
        imageHeight = height;
        return stitch(lines,width);
    }

    private static Summary.Page stitch(List<OcrLine> lines, int width) throws IOException {
        StringBuilder text = new StringBuilder();
        List<String> low = new ArrayList<>();
        OcrLine previous = null;
        for (OcrLine line : lines) {
            if (previous != null) {
                boolean sameBlock = line.band == previous.band && line.block == previous.block;
                int lineHeight = Math.max(line.box.height(),previous.box.height());
                int gap = line.box.top - previous.box.bottom;
                boolean wrappedAcrossCut = line.band != previous.band && gap >= -lineHeight/3 && gap <= lineHeight
                        && previous.box.right >= .68*width && Math.abs(line.box.left-previous.box.left) <= 3L*lineHeight;
                if (!(sameBlock || wrappedAcrossCut) || startsField(line.value)
                        || previous.value.matches(".*[。！？；：:]$")) text.append('\n');
            }
            line.textOffset = text.length();
            text.append(line.value);
            if (line.uncertain || line.nearCut()) low.add(line.value);
            previous = line;
            if (text.length()>TEXT_LIMIT) throw new IOException("图片文字过多，请分段整理。");
        }
        String warning = text.length()==0 ? "没有识别到文字，请查看原图或使用更清晰的文件。"
                : width<350 ? "文字清晰度可能不足，请核对原图。" : "";
        return new Summary.Page(1,text.toString(),true,warning,low);
    }
    Rect quoteRegion(String quote) {
        if (imageLines.isEmpty() || quote.isEmpty()) return null;
        String text = pages.get(0).text;
        Rect region = new Rect();
        for (String sentence : quote.split("\n")) {
            int start = text.indexOf(sentence);
            if (start < 0 || text.indexOf(sentence,start+1) >= 0) return null;
            int end = start + sentence.length();
            for (OcrLine line : imageLines) {
                if (line.textOffset >= end) break;
                if (line.textOffset+line.value.length() > start) region.union(line.box);
            }
        }
        if (region.isEmpty() || region.height()>2L*imageWidth) return null;
        region.inset(-32,-Math.max(80, Math.min(imageWidth/4,region.height())));
        return region.intersect(0,0,imageWidth,imageHeight) ? region : null;
    }

    Bitmap previewRegion(Rect upright) throws IOException {
        BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(file.getPath(),false);
        if (decoder == null) throw new IOException("无法解码原图局部");
        try {
            Matrix orient = orientation();
            RectF bounds = new RectF(0,0,decoder.getWidth(),decoder.getHeight());
            orient.mapRect(bounds);
            orient.postTranslate(-bounds.left,-bounds.top);
            Matrix inverse = new Matrix();
            orient.invert(inverse);
            RectF mapped = new RectF(upright);
            inverse.mapRect(mapped);
            Rect encoded = new Rect();
            mapped.round(encoded);
            if (!encoded.intersect(0,0,decoder.getWidth(),decoder.getHeight())) throw new IOException("原图区域超出范围");
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inSampleSize=1;
            while (Math.max(encoded.width(),encoded.height())/options.inSampleSize>2400) options.inSampleSize*=2;
            Bitmap b=decoder.decodeRegion(encoded,options);
            if (b==null) throw new IOException("无法解码原图局部");
            Bitmap rotated=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),orient,true);
            if(rotated!=b)b.recycle();
            return rotated;
        } finally {decoder.recycle();}
    }
    private void pdf(Context ctx, Progress p) throws Exception {
        PDFBoxResourceLoader.init(ctx);
        try (PDDocument doc = PDDocument.load(file);
             ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(fd)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            int total = doc.getNumberOfPages(), chars = 0;
            for (int n=1;n<=total;n++) {
                check(); p.show("正在读取第 " + n + " / " + total + " 页…");
                stripper.setStartPage(n); stripper.setEndPage(n);
                String text = "";
                try { text = stripper.getText(doc).trim(); } catch (IOException ignored) { }
                Summary.Page page;
                if (text.replaceAll("[\\s\\d\\p{Punct}第页共]","").length() >= 8 && text.indexOf('\uFFFD')<0) {
                    page = new Summary.Page(n,text,false,"");
                } else {
                    try {
                        Bitmap bitmap = render(renderer,n);
                        try { page = ocr(recognizer(),bitmap,n); } finally { bitmap.recycle(); }
                        if (page.text.isEmpty() && !text.isEmpty()) page = new Summary.Page(n,text,false,"仅提取到少量文字，请核对本页。");
                    } catch (InterruptedException e) { throw e; }
                    catch (Exception e) { page = new Summary.Page(n,text,false,"本页未能完整识别，请查看原页。"); }
                }
                chars += page.text.length();
                if (chars>TEXT_LIMIT) throw new IOException("文件文字过多，请拆分 PDF。");
                pages.add(page);
            }
        }
    }
    private void docx() throws Exception {
        final String w = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
        try (ZipFile zip = new ZipFile(file)) {
            ZipEntry entry = zip.getEntry("word/document.xml");
            if (entry == null || entry.getSize()>20_000_000) throw new IOException("Word 正文缺失或过大。");
            try (InputStream in = zip.getInputStream(entry)) {
                XmlPullParser x = Xml.newPullParser();
                x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);
                x.setInput(in,null);
                StringBuilder s = new StringBuilder();
                int deleted = 0, table = 0;
                boolean hasImage = false;
                for (int e=x.getEventType(); e!=XmlPullParser.END_DOCUMENT; e=x.next()) {
                    check();
                    if (!w.equals(x.getNamespace())) continue;
                    String tag=x.getName();
                    if (e==XmlPullParser.START_TAG) {
                        if ("del".equals(tag)) deleted++;
                        if ("tbl".equals(tag)) table++;
                        if (deleted>0) continue;
                        if ("t".equals(tag)) s.append(x.nextText());
                        if ("drawing".equals(tag) || "pict".equals(tag)) hasImage=true;
                        if ("tab".equals(tag)) s.append(' ');
                        if ("br".equals(tag)) s.append('\n');
                    } else if (e==XmlPullParser.END_TAG) {
                        if ("del".equals(tag)) deleted--;
                        if ("tbl".equals(tag)) table--;
                        if ("p".equals(tag) && deleted==0) s.append(table>0?' ':'\n');
                        if ("tr".equals(tag)) s.append('\n');
                    }
                    if (s.length()>TEXT_LIMIT) throw new IOException("Word 正文过长，请拆分文件。");
                }
                pages.add(new Summary.Page(1,s.toString(),false,hasImage?"Word 含嵌入图片，图片内容请单独分享识别。":""));
            }
        }
    }
    Bitmap preview(int n) throws IOException {
        if ("pdf".equals(kind)) {
            try (ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
                 PdfRenderer renderer=new PdfRenderer(fd)) { return render(renderer,n); }
        }
        BitmapFactory.Options o = imageBounds();
        o.inSampleSize=1;
        while ((long)o.outWidth*o.outHeight / ((long)o.inSampleSize*o.inSampleSize)>8_000_000L
                || Math.max(o.outWidth,o.outHeight)/o.inSampleSize>4096) o.inSampleSize*=2;
        o.inJustDecodeBounds=false;
        Bitmap b=BitmapFactory.decodeFile(file.getPath(),o);
        if (b==null) throw new IOException("图片读取失败。");
        Matrix m=orientation();
        if (m.isIdentity()) return b;
        Bitmap rotated=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),m,true);
        if (rotated!=b) b.recycle();
        return rotated;
    }
    private BitmapFactory.Options imageBounds() throws IOException {
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),options);
        if(options.outWidth<=0 || options.outHeight<=0)throw new IOException("图片无法解码，请换用 JPG 或 PNG。");
        return options;
    }
    private Matrix orientation() throws IOException {
        ExifInterface exif=new ExifInterface(file);
        Matrix matrix=new Matrix();
        if(exif.isFlipped())matrix.postScale(-1,1);
        matrix.postRotate(exif.getRotationDegrees());
        return matrix;
    }
    private static Bitmap render(PdfRenderer renderer,int n) {
        try (PdfRenderer.Page page=renderer.openPage(n-1)) {
            float scale=2200f/Math.max(page.getWidth(),page.getHeight());
            Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(page.getWidth()*scale)),
                    Math.max(1,Math.round(page.getHeight()*scale)),Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            page.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); return b;
        }
    }
}
