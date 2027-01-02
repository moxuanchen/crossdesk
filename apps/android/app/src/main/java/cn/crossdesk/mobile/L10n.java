package cn.crossdesk.mobile;

import android.content.Context;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Native resource lookup; never translates remote content, file names or protocol data. */
public final class L10n {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d+)\\}");
    private static volatile Context application;
    public static void initialize(Context context) { application = context.getApplicationContext(); }
    public static String tr(String key) {
        Context context = application;
        Integer id = LocalizationKeys.IDS.get(key);
        return context == null || id == null ? key : context.getString(id);
    }
    public static String format(String key, Object... args) {
        Matcher matcher = PLACEHOLDER.matcher(tr(key));
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            int index = Integer.parseInt(matcher.group(1));
            String value = index < args.length ? String.valueOf(args[index]) : matcher.group();
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(result);
        return result.toString();
    }
    public static boolean isChinese() {
        Context context = application;
        Locale locale = context == null ? Locale.getDefault()
                : context.getResources().getConfiguration().getLocales().get(0);
        return locale.getLanguage().equals("zh");
    }
    private L10n() {}
}
