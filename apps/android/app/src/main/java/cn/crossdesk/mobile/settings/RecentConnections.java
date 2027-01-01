package cn.crossdesk.mobile.settings;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import cn.crossdesk.mobile.L10n;

/** History and encrypted passwords are isolated by server; history never contains secrets. */
public final class RecentConnections {
    private final SharedPreferences preferences;
    private final SecretStore secrets;
    private final Context context;
    public RecentConnections(Context context){this.context=context.getApplicationContext();preferences=context.getSharedPreferences("settings",Context.MODE_PRIVATE);secrets=new SecretStore(context);}
    private String key(String server){return "recentList:"+server;}
    private String credential(String server,String id){return "remote-password:"+server+":"+id;}
    public static final String PENDING_UNLOCK = "pending:";
    // [custom] Prefix for UU-Remote-style lock-screen fill PIN/password entries.
    public static final String FILL_UNLOCK = "fill:";
    public static String unlockKey(String server, String id) {
        return "windows-unlock-v1:" + storageKey(server, id);
    }
    public static String storageKey(String server, String id) {
        byte[] scope = new JSONArray().put(server).put(id).toString().getBytes(StandardCharsets.UTF_8);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(scope);
            StringBuilder key = new StringBuilder(64);
            for (byte b : hash) key.append(String.format(Locale.ROOT, "%02x", b & 255));
            return key.toString();
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
    public SharedPreferences deviceProfile(String server, String id) {
        String key = storageKey(server.toLowerCase(Locale.ROOT), id);
        return context.getSharedPreferences("session-profile-" + key, Context.MODE_PRIVATE);
    }
    public JSONArray list(String server){
        try {
            if(!preferences.contains(key(server))){
                String legacy=preferences.getString("recent:"+server,"");
                if(!legacy.isEmpty())return new JSONArray().put(new JSONObject().put("id",legacy).put("name",legacy));
            }
            return new JSONArray(preferences.getString(key(server),"[]"));
        }
        catch(org.json.JSONException error){return new JSONArray();}
    }
    public boolean remembersPassword(String server,String id){
        JSONObject item = find(list(server), id);
        return item != null && item.optBoolean("remember");
    }
    public String fingerprint(String server,String id) {
        JSONObject item=find(list(server),id);
        String key=item==null?"":item.optString("spki");
        return key.matches("[0-9a-f]{64}")?key:"";
    }
    private String boundCredential(String server,String id,String ref) {
        return credential(server,id)+":domain-v1:"+ref;
    }
    public String password(String server,String id)throws Exception {
        JSONObject item=find(list(server),id);
        if(!id.contains(":")) return secrets.get(credential(server,id));
        if(item==null || !item.optBoolean("remember") || item.optString("credentialRef").isEmpty()){
            // Drop legacy unpinned direct passwords; the user re-enters once so
            // the credential can be bound to the host certificate fingerprint.
            secrets.remove(credential(server,id));
            return "";
        }
        secrets.remove(credential(server,id));
        String key=fingerprint(server,id);
        String value=secrets.get(boundCredential(server,id,item.getString("credentialRef")));
        return !key.isEmpty() && value.startsWith(key+":") && value.substring(65).matches("[A-Za-z0-9]{6}")
            ? value.substring(65) : "";
    }
    private void removeBound(String server,JSONObject item) {
        String ref=item.optString("credentialRef");
        if(!ref.isEmpty())secrets.remove(boundCredential(server,item.optString("id"),ref));
    }
    public static boolean supportsWindowsUnlock(JSONObject item) {
        String platform = item.optString("platform");
        return platform.isEmpty() || platform.equals("unknown") || platform.equals("windows");
    }

    public String editPassword(String server, String id, boolean lock, String password, boolean blank) {
        JSONArray records = list(server);
        JSONObject item = find(records, id);
        if (item == null) return L10n.tr("保存失败，请重试");
        try {
            if (lock) {
                // Store lock-screen password/PIN for fill unlock; empty clears it.
                if (!supportsWindowsUnlock(item)) return L10n.tr("无法提交 Windows 密码。");
                return saveFillPassword(server, id, password);
            } else {
                boolean direct = id.contains(":");
                if (direct && !password.matches("[A-Za-z0-9]{6}"))
                    return L10n.tr("访问密码必须为 6 位英文字母或数字，区分大小写。");
                if (blank || !password.matches("[A-Za-z0-9]{1,6}"))
                    return L10n.tr("请输入 1–6 位英文字母或数字密码");
                if (direct) {
                    String pin = item.optString("spki"), ref = item.optString("credentialRef");
                    if (ref.isEmpty() || !pin.matches("[0-9a-f]{64}"))
                        return L10n.tr("请先通过此域名连接并勾选「保存密码」，以确认设备身份。");
                    secrets.put(boundCredential(server, id, ref), pin + ":" + password);
                } else {
                    secrets.put(credential(server, id), password);
                }
                if (!item.optBoolean("remember")) {
                    item.put("remember", true);
                    if (!preferences.edit().putString(key(server), records.toString()).commit())
                        return L10n.tr("保存失败，请重试");
                }
            }
            return "";
        } catch (Exception error) {
            return L10n.tr("无法保存密码，请检查系统凭据库后重试。");
        }
    }

    public static boolean validUnlockPassword(String password, boolean blank) {
        if (blank != password.isEmpty() || password.indexOf('\0') >= 0) return false;
        byte[] bytes = password.getBytes(StandardCharsets.UTF_8);
        java.util.Arrays.fill(bytes, (byte) 0);
        return bytes.length <= 1024;
    }
    // [custom] Read/write encrypted lock-screen fill password/PIN per device.
    public static boolean validFillPassword(String password) {
        return validUnlockPassword(password, false) && password.indexOf('\r') < 0 &&
                password.indexOf('\n') < 0 && password.indexOf('\t') < 0;
    }
    public boolean hasFillPassword(String server, String id) { return secrets.contains(unlockKey(server, id)); }
    public String savedFillPassword(String server, String id) {
        try {
            String raw = secrets.get(unlockKey(server, id));
            if (raw.startsWith(FILL_UNLOCK)) return raw.substring(FILL_UNLOCK.length());
            if (raw.startsWith(PENDING_UNLOCK)) {
                String value = raw.substring(PENDING_UNLOCK.length());
                return value.startsWith("P") && value.length() > 1 ? value.substring(1) : "";
            }
            int separator = raw.indexOf(':');
            if (separator > 0 && raw.substring(0, separator).matches("CrossDesk/WindowsUnlock/viewer/[0-9a-f]{64}")) {
                String value = raw.substring(separator + 1);
                return value.startsWith("P") && value.length() > 1 ? value.substring(1) : "";
            }
        } catch (Exception ignored) { }
        return "";
    }
    public String saveFillPassword(String server, String id, String password) {
        try {
            if (password == null || password.isEmpty()) {
                secrets.remove(unlockKey(server, id));
                return "";
            }
            if (!validFillPassword(password)) return L10n.tr("无法提交 Windows 密码。");
            secrets.put(unlockKey(server, id), FILL_UNLOCK + password);
            return "";
        } catch (Exception error) {
            return L10n.tr("无法保存密码，请检查系统凭据库后重试。");
        }
    }
    public JSONObject find(String server,String id){return find(list(server),id);}
    public boolean contains(String server,String id){return find(server,id) != null;}
    public static String displayName(JSONObject item) {
        String alias = item.optString("alias");
        return alias.isEmpty() ? item.optString("name", item.optString("id")) : alias;
    }
    public static Set<String> groups(JSONObject item) {
        Set<String> names = new TreeSet<>();
        JSONArray groups = item.optJSONArray("groups");
        if (groups == null) return names;
        for (int i = 0; i < groups.length(); i++) {
            String name = groups.optString(i).trim();
            if (!name.isEmpty()) names.add(name);
        }
        return names;
    }
    public static Set<String> availableGroups(JSONArray records) {
        Set<String> names = new TreeSet<>();
        for (int i = 0; i < records.length(); i++) {
            JSONObject item = records.optJSONObject(i);
            if (item != null) names.addAll(groups(item));
        }
        return names;
    }
    private JSONObject find(JSONArray records, String id) {
        for (int i = 0; i < records.length(); i++) {
            JSONObject item = records.optJSONObject(i);
            if (item != null && id.equals(item.optString("id"))) return item;
        }
        return null;
    }
    public boolean deleteGroup(String server, String name) {
        if (name.isEmpty()) return true;
        JSONArray records = list(server);
        boolean changed = false;
        for (int i = 0; i < records.length(); i++) {
            JSONObject item = records.optJSONObject(i);
            if (item == null) continue;
            JSONArray groups = item.optJSONArray("groups");
            if (groups == null) continue;
            for (int j = groups.length() - 1; j >= 0; j--) {
                if (name.equals(groups.optString(j).trim())) {
                    groups.remove(j);
                    changed = true;
                }
            }
        }
        return !changed || preferences.edit().putString(key(server), records.toString()).commit();
    }

    public void edit(String server, String id, String alias, Set<String> groups) {
        JSONArray records = list(server);
        JSONObject item = find(records, id);
        if (item == null) return;
        try {
            if (alias != null) item.put("alias", alias.trim());
            if (groups != null) item.put("groups", new JSONArray(groups));
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
        preferences.edit().putString(key(server), records.toString()).apply();
    }
    public void save(String server,String id,String name,String platform,boolean remember,String password)throws Exception{
        save(server,id,name,platform,remember,password,"");
    }
    public void save(String server,String id,String name,String platform,boolean remember,String password,String pin)throws Exception{
        if(remember&&password.isEmpty())throw new IllegalArgumentException("Cannot remember an empty password");
        boolean direct=id.contains(":");
        if(direct && remember && !pin.matches("[0-9a-f]{64}"))throw new IllegalStateException("Missing peer key");
        if(!direct){if(remember)secrets.put(credential(server,id),password);else secrets.remove(credential(server,id));}
        else secrets.remove(credential(server,id));
        JSONArray old = list(server);
        JSONObject item = find(old, id);
        if (item == null) item = new JSONObject().put("id", id).put("name", id);
        String oldRef=item.optString("credentialRef");
        String oldPin=item.optString("spki");
        String newRef = "";
        if (direct && remember) {
            newRef = java.util.UUID.randomUUID().toString();
            secrets.put(boundCredential(server, id, newRef), pin + ":" + password);
            item.put("credentialRef", newRef).put("spki", pin);
        } else {
            item.remove("credentialRef");
            item.remove("spki");
        }
        if (!name.isEmpty() && !name.equals(id)) item.put("name", name);
        item.put("platform", platform).put("remember", remember);
        JSONArray result = new JSONArray().put(item);
        for (int i = 0; i < old.length() && result.length() < 20; i++) {
            JSONObject entry = old.optJSONObject(i);
            if (entry != null && !id.equals(entry.optString("id"))) result.put(entry);
        }
        if (!preferences.edit().putString(key(server), result.toString()).commit()) {
            if (!newRef.isEmpty()) secrets.remove(boundCredential(server, id, newRef));
            throw new IllegalStateException("Cannot save recent connection");
        }
        if (direct && !oldPin.isEmpty() && !pin.isEmpty() && !oldPin.equals(pin))
            secrets.remove(unlockKey(server, id));
        if (!oldRef.isEmpty()) secrets.remove(boundCredential(server, id, oldRef));
        for (int i = 0; i < old.length(); i++) {
            JSONObject dropped = old.optJSONObject(i);
            if (dropped != null && find(result, dropped.optString("id")) == null) {
                removeBound(server, dropped);
                secrets.remove(unlockKey(server, dropped.optString("id")));
                RemotePreviewStore.get(context).remove(server, dropped.optString("id"));
            }
        }
    }
    public void metadata(String server,String id,String name,String platform){
        JSONArray all=list(server);
        JSONObject item = find(all, id);
        if (item == null) return;
        try {
            if (!name.trim().isEmpty()) item.put("name", name.trim());
            item.put("platform", platform);
        } catch (JSONException ignored) { return; }
        preferences.edit().putString(key(server),all.toString()).apply();
    }
    public void delete(String server,String id){
        JSONArray result=new JSONArray(),old=list(server);for(int i=0;i<old.length();i++){JSONObject entry=old.optJSONObject(i);if(entry!=null&&!id.equals(entry.optString("id")))result.put(entry);}
        if(!preferences.edit().putString(key(server),result.toString()).commit())return;
        JSONObject removed=find(old,id);if(removed!=null)removeBound(server,removed);
        secrets.remove(credential(server,id));
        secrets.remove(unlockKey(server, id));
        deviceProfile(server, id).edit().clear().apply();
        RemotePreviewStore.get(context).remove(server,id);
    }
}
