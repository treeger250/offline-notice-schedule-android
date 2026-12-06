package cn.quicknotice.reader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

abstract class LanguageActivity extends Activity {
    private static final String[] TAGS={"zh","en","ja"};
    private static final String[] NAMES={"中文","English","日本語"};

    @Override protected void attachBaseContext(Context base){
        String tag=base.getSharedPreferences("interface",MODE_PRIVATE).getString("language","zh");
        Configuration config=new Configuration(base.getResources().getConfiguration());
        config.setLocale(Locale.forLanguageTag(tag));
        super.attachBaseContext(base.createConfigurationContext(config));
    }

    protected void chooseLanguage(){
        int selected=java.util.Arrays.asList(TAGS).indexOf(getSharedPreferences("interface",MODE_PRIVATE).getString("language","zh"));
        new AlertDialog.Builder(this).setTitle(R.string.language).setSingleChoiceItems(NAMES,selected,(dialog,index)->{
            dialog.dismiss();
            if(index==selected)return;
            getSharedPreferences("interface",MODE_PRIVATE).edit().putString("language",TAGS[index]).apply();
            setIntent(new Intent(this,ReaderActivity.class));
            recreate();
        }).show();
    }

    // Translate app-generated status messages and labels only. Never send document text here.
    protected String interfaceText(String value){
        switch(value){
            case "事项": return getString(R.string.earlier);
            case "信息": return getString(R.string.info);
            case "注意事项": return getString(R.string.attention);
            case "时间和地点": return getString(R.string.where);
            case "每时段岗位": return getString(R.string.roles);
            case "服务地点及人数": return getString(R.string.location_count);
            case "服务时段": return getString(R.string.slots);
            case "报名方式": return getString(R.string.registration);
            case "招募对象": return getString(R.string.audience);
            case "其他说明": return getString(R.string.other_notes);
            case "检查清单": return getString(R.string.checklist);
            case "谁要到场": return getString(R.string.attendance);
            case "穿什么": return getString(R.string.clothes);
            case "班级要做什么": return getString(R.string.class_tasks);
            case "入场证件": return getString(R.string.entry_id);
            case "考试场次": return getString(R.string.exams);
            case "提议": return getString(R.string.proposal);
            case "表决结果": return getString(R.string.outcome);
            case "观察结果": return getString(R.string.observed);
            case "目标或预期": return getString(R.string.target);
            case "期限依据": return getString(R.string.reason);
            case "没有读到文字，请重新复制通告。": return getString(R.string.doc_empty);
            case "通告过长，请分段整理（每次最多 50 万字）。": return getString(R.string.doc_long);
            case "请通过系统文件选择器重新打开文件。": return getString(R.string.doc_picker);
            case "未能打开文件。": return getString(R.string.doc_open);
            case "文件超过 100 MB，请拆分后再试。": return getString(R.string.doc_size);
            case "正在识别图片文字…": return getString(R.string.ocr_progress);
            case "文本过长，请分段整理。": return getString(R.string.doc_split);
            case "请选择 PDF、Word (.docx)、图片或纯文本。": return getString(R.string.doc_type);
            case "操作已取消。": return getString(R.string.doc_cancel);
            case "没有识别到文字，请查看原图或使用更清晰的文件。": return getString(R.string.ocr_none);
            case "文字清晰度可能不足，请核对原图。": return getString(R.string.ocr_blur);
            case "此格式无法分段解码，已使用整图预览识别，请核对原图。": return getString(R.string.ocr_preview);
            case "长图局部读取失败，请检查图片或分段分享。": return getString(R.string.long_image);
            case "图片文字过多，请分段整理。": return getString(R.string.ocr_long);
            case "无法解码原图局部": return getString(R.string.decode);
            case "原图区域超出范围": return getString(R.string.bounds);
            case "仅提取到少量文字，请核对本页。": return getString(R.string.few);
            case "本页未能完整识别，请查看原页。": return getString(R.string.incomplete);
            case "图片读取失败。": return getString(R.string.image_read);
            case "图片无法解码，请换用 JPG 或 PNG。": return getString(R.string.image_decode);
            case "文件文字过多，请拆分 PDF。": return getString(R.string.pdf_long);
            case "Word 含嵌入图片，图片内容请单独分享识别。": return getString(R.string.word_image);
            case "Word 正文过长，请拆分文件。": return getString(R.string.word_long);
            case "Word 正文缺失或过大。": return getString(R.string.word_empty);
            default:
                Matcher progress=Pattern.compile("^(正在读取第 |正在识别长图第 )([0-9]+) / ([0-9]+) (?:页|段)…$").matcher(value);
                if(progress.matches())return getString(value.startsWith("正在读取")?R.string.progress_page:R.string.progress_band,progress.group(2),progress.group(3));
                return value;
        }
    }
}
