package git.artdeell.mojo.fragments;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import git.artdeell.mojo.Tools;
import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.tasks.mojson.MoJsonExtras;
import git.artdeell.mojo.utils.DownloadUtils;

/** Helpers shared by the profile settings screen */
final class ModTools {
    static final String API = "https://api.modrinth.com/v2";

    static class Profile {
        String id = "";
        String loader; // null for vanilla
        String game = "";
    }

    static class Mod {
        File file;
        String sha1;
        JSONObject current; // Modrinth version of the installed file, null if unknown
        JSONObject latest;  // newest version for this profile, null if none
        boolean checked;    // false when Modrinth could not be reached

        boolean enabled() { return file.getName().endsWith(".jar"); }
        boolean known() { return current != null; }
        boolean compatible(Profile p) {
            if(current == null || p.loader == null) return current == null;
            JSONArray games = current.optJSONArray("game_versions");
            JSONArray loaders = current.optJSONArray("loaders");
            return contains(games, p.game) && (contains(loaders, p.loader)
                    || (p.loader.equals("quilt") && contains(loaders, "fabric")));
        }
        boolean hasUpdate(Profile p) {
            if(current == null || latest == null) return false;
            if(current.optString("id").equals(latest.optString("id"))) return false;
            // Never downgrade a mod that already works
            return !compatible(p) || latest.optString("date_published")
                    .compareTo(current.optString("date_published")) > 0;
        }
    }

    static boolean contains(JSONArray array, String value) {
        for(int i = 0; array != null && i < array.length(); i++) {
            if(value.equals(array.optString(i))) return true;
        }
        return false;
    }

    static Profile profile(Instance instance) {
        Profile profile = new Profile();
        if(instance.versionId == null) return profile;
        profile.id = MoJsonExtras.normalizeVersionId(instance.versionId);
        profile.game = profile.id;
        String lower = profile.id.toLowerCase();
        if(lower.contains("neoforge")) profile.loader = "neoforge";
        else if(lower.contains("forge")) profile.loader = "forge";
        else if(lower.contains("quilt")) profile.loader = "quilt";
        else if(lower.contains("fabric")) profile.loader = "fabric";
        try {
            String json = Tools.read(Tools.DIR_HOME_VERSION + "/" + profile.id + "/" + profile.id + ".json");
            profile.game = new JSONObject(json).optString("inheritsFrom", profile.id);
        } catch (Exception ignored) {
            // The version was never downloaded, its id is the best guess
        }
        return profile;
    }

    static List<Mod> listMods(File modsDir) {
        List<Mod> mods = new ArrayList<>();
        File[] files = modsDir.listFiles();
        if(files == null) return mods;
        Arrays.sort(files);
        for(File file : files) {
            String name = file.getName();
            if(!file.isFile() || !(name.endsWith(".jar") || name.endsWith(".jar.disabled"))) continue;
            Mod mod = new Mod();
            mod.file = file;
            mods.add(mod);
        }
        return mods;
    }

    /** Fills in what Modrinth knows about the mods */
    static void identify(List<Mod> mods, Profile profile) throws Exception {
        if(mods.isEmpty()) return;
        JSONArray hashes = new JSONArray();
        for(Mod mod : mods) {
            mod.sha1 = hash(mod.file, "SHA-1");
            hashes.put(mod.sha1);
        }
        JSONObject body = new JSONObject().put("hashes", hashes).put("algorithm", "sha1");
        JSONObject current = post(API + "/version_files", body);
        JSONObject latest = new JSONObject();
        if(profile.loader != null) {
            JSONArray loaders = new JSONArray().put(profile.loader);
            if(profile.loader.equals("quilt")) loaders.put("fabric");
            body.put("loaders", loaders).put("game_versions", new JSONArray().put(profile.game));
            latest = post(API + "/version_files/update", body);
        }
        for(Mod mod : mods) {
            mod.current = current.optJSONObject(mod.sha1);
            mod.latest = latest.optJSONObject(mod.sha1);
            mod.checked = true;
        }
    }

    static JSONObject post(String url, JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("User-Agent", "TrapLauncher");
            try(DataOutputStream out = new DataOutputStream(connection.getOutputStream())) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            if(connection.getResponseCode() != 200) throw new IOException("Modrinth hatası " + connection.getResponseCode());
            try(InputStream input = connection.getInputStream()) {
                return new JSONObject(new String(readAll(input), StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }

    static JSONObject primaryFile(JSONObject version) throws Exception {
        JSONArray files = version.getJSONArray("files");
        for(int i = 0; i < files.length(); i++) {
            if(files.getJSONObject(i).optBoolean("primary")) return files.getJSONObject(i);
        }
        return files.getJSONObject(0);
    }

    static void update(Mod mod) throws Exception {
        JSONObject file = primaryFile(mod.latest);
        String name = new File(file.getString("filename")).getName();
        if(!mod.enabled()) name += ".disabled";
        File part = new File(mod.file.getParentFile(), name + ".part");
        DownloadUtils.downloadFile(file.getString("url"), part);
        File target = new File(mod.file.getParentFile(), name);
        if(!mod.file.delete() || !part.renameTo(target)) throw new IOException("Dosya değiştirilemedi: " + name);
        mod.file = target;
    }

    static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[16384];
        int read;
        while((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
    }

    static byte[] readAll(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        copy(input, bytes);
        return bytes.toByteArray();
    }

    static String hash(File file, String algorithm) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        byte[] buffer = new byte[16384];
        try(InputStream input = new FileInputStream(file)) {
            int read;
            while((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder hex = new StringBuilder();
        for(byte b : digest.digest()) hex.append(String.format("%02x", b & 0xff));
        return hex.toString();
    }

    /** Copies a game directory, leaving the profile's own metadata behind */
    static void copyTree(File source, File target) throws IOException {
        // A profile that was never played has no game folder yet
        if(!source.exists()) return;
        if(source.isDirectory()) {
            if(!target.isDirectory() && !target.mkdirs()) throw new IOException("Klasör açılamadı: " + target);
            File[] children = source.listFiles();
            if(children == null) return;
            for(File child : children) {
                if(child.getName().equals("mojo_instance.json") || child.getName().equals("playtime.txt")) continue;
                copyTree(child, new File(target, child.getName()));
            }
        } else {
            try(InputStream input = new FileInputStream(source); OutputStream output = new FileOutputStream(target)) {
                copy(input, output);
            }
        }
    }

    static void addToZip(ZipOutputStream zip, File file, String name) throws IOException {
        if(file.isDirectory()) {
            File[] children = file.listFiles();
            if(children == null) return;
            for(File child : children) {
                if(child.getName().equals("mojo_instance.json")) continue;
                addToZip(zip, child, name + "/" + child.getName());
            }
        } else if(file.isFile()) {
            zip.putNextEntry(new ZipEntry(name));
            try(InputStream input = new FileInputStream(file)) {
                copy(input, zip);
            }
            zip.closeEntry();
        }
    }

    /** Reads fabric.mod.json of a jar, including the jars nested inside it */
    static void readFabricJson(InputStream jar, List<JSONObject> found, int depth) {
        try {
            ZipInputStream zip = new ZipInputStream(jar);
            ZipEntry entry;
            while((entry = zip.getNextEntry()) != null) {
                if(entry.getName().equals("fabric.mod.json")) {
                    JSONObject json = new JSONObject(new String(readAll(zip), StandardCharsets.UTF_8));
                    json.put("trapNested", depth > 0);
                    found.add(json);
                } else if(depth < 3 && entry.getName().endsWith(".jar")) {
                    readFabricJson(new java.io.ByteArrayInputStream(readAll(zip)), found, depth + 1);
                }
            }
        } catch (Exception ignored) {
            // A jar with broken metadata is left out of the check
        }
    }
}
