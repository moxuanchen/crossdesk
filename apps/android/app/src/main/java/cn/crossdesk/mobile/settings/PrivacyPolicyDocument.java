package cn.crossdesk.mobile.settings;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.R;
import cn.crossdesk.mobile.ui.MobileUi;

/** The same bundled policy as iOS, readable before any network consent. */
public final class PrivacyPolicyDocument {
    public final boolean available;
    public final String text;

    public PrivacyPolicyDocument(Context context){this(load(context),L10n.isChinese());}
    public PrivacyPolicyDocument(String document){this(document,true);}
    private PrivacyPolicyDocument(String document,boolean chinese){
        available=document!=null&&!document.trim().isEmpty();
        String value=available?document:L10n.tr("隐私政策暂时无法读取，请拒绝联网并重新安装应用。");
        int start=value.indexOf("## 中文\n"),end=start<0?-1:value.indexOf("## English",start);
        text=chinese&&start>=0&&end>start?value.substring(start+"## 中文\n".length(),end).trim():
                !chinese&&end>=0?value.substring(end+"## English".length()).trim():value;
    }
    private static String load(Context context){
        try(var input=context.getAssets().open("PRIVACY.md");var output=new java.io.ByteArrayOutputStream()){
            byte[] buffer=new byte[8192];int count;while((count=input.read(buffer))!=-1)output.write(buffer,0,count);return output.toString("UTF-8");
        }catch(IOException error){return null;}
    }
    public ScrollView view(MobileUi ui){
        ScrollView scroll=new ScrollView(ui.context);scroll.setId(R.id.page_scroll);scroll.setOverScrollMode(android.view.View.OVER_SCROLL_NEVER);
        LinearLayout content=ui.column();content.setPadding(ui.dp(20),ui.dp(20),ui.dp(20),ui.dp(20));scroll.addView(content);
        for(String paragraph:text.split("\n\n")){
            paragraph=paragraph.trim();if(paragraph.isEmpty()||paragraph.equals("---"))continue;
            boolean heading=paragraph.startsWith("#"),date=paragraph.startsWith("更新日期：")||paragraph.startsWith("Last updated:");
            String value=heading?paragraph.replaceFirst("^#+\\s*",""):paragraph.replace("**","");
            TextView label=ui.text(value,date?12:16,heading);label.setTextIsSelectable(true);label.setLineSpacing(ui.dp(4),1);
            if(date)label.setTextColor(ui.secondary);
            LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(-1,-2);spacing.bottomMargin=ui.dp(14);content.addView(label,spacing);
        }
        return scroll;
    }
}
