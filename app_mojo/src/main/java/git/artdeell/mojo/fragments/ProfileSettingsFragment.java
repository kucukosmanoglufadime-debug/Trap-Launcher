package git.artdeell.mojo.fragments;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.instances.Instances;
import git.artdeell.mojo.modding.fabric.FabricVersion;
import git.artdeell.mojo.modding.fabric.FabriclikeUtils;
import git.artdeell.mojo.modding.modpacks.api.ModrinthApi;
import git.artdeell.mojo.prefs.LauncherPreferences;

/** Everything about the selected profile: mods, version, copies, backups, packs and logs */
public class ProfileSettingsFragment extends Fragment {
    public static final String TAG = "ProfileSettingsFragment";

    private interface Job { void run() throws Exception; }

    private final ActivityResultLauncher<String> mBackupTarget = registerForActivityResult(
            new ActivityResultContracts.CreateDocument(), this::backup);
    private final ActivityResultLauncher<String> mExportTarget = registerForActivityResult(
            new ActivityResultContracts.CreateDocument(), this::exportPack);
    private final ActivityResultLauncher<String> mRestoreSource = registerForActivityResult(
            new ActivityResultContracts.GetContent(), this::restore);
    private final ActivityResultLauncher<String> mImportSource = registerForActivityResult(
            new ActivityResultContracts.GetContent(), this::importPack);

    private TextView mStatus;
    private Context mApp;
    private boolean mBusy;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        Context context = inflater.getContext();
        mApp = context.getApplicationContext();
        int pad = (int) (12 * context.getResources().getDisplayMetrics().density);
        ScrollView scroll = new ScrollView(context);
        scroll.setBackgroundResource(R.color.background_app);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        mStatus = new TextView(context);
        mStatus.setTextColor(Color.WHITE);
        mStatus.setPadding(0, 0, 0, pad);
        root.addView(mStatus);

        add(root, "Modlar", this::showMods);
        add(root, "Çakışma / bağımlılık kontrolü", this::checkConflicts);
        add(root, "Sürüm değiştir", this::chooseVersion);
        add(root, "Profili kopyala", this::cloneProfile);
        add(root, "Yedekle", () -> mBackupTarget.launch("trap-yedek.zip"));
        add(root, "Yedekten geri yükle", () -> mRestoreSource.launch("*/*"));
        add(root, "Modpack dışa aktar (.mrpack)", () -> mExportTarget.launch("trap-modpack.mrpack"));
        add(root, "Modpack içe aktar (.mrpack)", () -> mImportSource.launch("*/*"));
        add(root, "Log / çökme analizi", this::analyzeLog);
        showHeader();
        return scroll;
    }

    private void add(LinearLayout root, String text, Runnable action) {
        Button button = new Button(root.getContext());
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(v -> {
            if(mBusy) status("Önceki işlem sürüyor, bekle.");
            else if(Instances.loadSelectedInstance() != null) action.run();
        });
        root.addView(button);
    }

    // ---- common ----

    private static File instanceRoot() {
        String name = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_INSTANCE, "");
        return new File(new File(Tools.DIR_GAME_HOME, "instances"), name);
    }

    private static File modsDir(Instance instance) {
        return new File(instance.getGameDirectory(), "mods");
    }

    private void showHeader() {
        Instance instance = Instances.loadSelectedInstance();
        if(instance == null) return;
        long seconds = 0;
        try {
            seconds = Long.parseLong(Tools.read(new File(instanceRoot(), "playtime.txt").getAbsolutePath()).trim());
        } catch (Exception ignored) {}
        ModTools.Profile profile = ModTools.profile(instance);
        status((instance.name == null || instance.name.isEmpty() ? profile.id : instance.name)
                + "\nSürüm: " + profile.id
                + "\nOynama süresi: " + (seconds / 3600) + " saat " + (seconds % 3600 / 60) + " dakika");
    }

    private void ui(Runnable action) {
        Tools.runOnUiThread(() -> {
            if(isAdded()) action.run();
        });
    }

    private void status(String text) {
        mStatus.setText(text);
    }

    private void work(String message, Job job) {
        mBusy = true;
        status(message);
        MojoApplication.sExecutorService.submit(() -> {
            try {
                job.run();
            } catch (Exception e) {
                ui(() -> status("Hata: " + e.getMessage()));
            } finally {
                Tools.runOnUiThread(() -> mBusy = false);
            }
        });
    }

    private void info(String title, String text) {
        new AlertDialog.Builder(requireContext()).setTitle(title).setMessage(text)
                .setPositiveButton(android.R.string.ok, null).show();
    }

    // ---- mods ----

    private void showMods() {
        Instance instance = Instances.loadSelectedInstance();
        work("Modlar okunuyor...", () -> {
            ModTools.Profile profile = ModTools.profile(instance);
            List<ModTools.Mod> mods = ModTools.listMods(modsDir(instance));
            boolean online = true;
            try {
                ModTools.identify(mods, profile);
            } catch (Exception e) {
                online = false;
            }
            boolean checked = online;
            ui(() -> {
                showHeader();
                if(mods.isEmpty()) info("Modlar", "Bu profilde mod yok. ⋮ → Mod indir ile ekleyebilirsin.");
                else showModList(profile, mods, checked);
            });
        });
    }

    private void showModList(ModTools.Profile profile, List<ModTools.Mod> mods, boolean online) {
        List<String> rows = new ArrayList<>();
        List<ModTools.Mod> updates = new ArrayList<>();
        for(ModTools.Mod mod : mods) {
            String row = mod.file.getName().replace(".disabled", "");
            if(!mod.enabled()) row += "\n(kapalı)";
            if(mod.known() && !mod.compatible(profile)) row = "❗ " + row + "\nBu sürümle uyumsuz";
            else if(mod.checked && !mod.known()) row += "\nModrinth'te yok, uyumu bilinmiyor";
            if(mod.hasUpdate(profile)) {
                row += "\n⬆ Güncelleme var";
                updates.add(mod);
            }
            rows.add(row);
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(requireContext(), android.R.layout.simple_list_item_1, rows) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                view.setTextSize(14);
                // Rows are reused, so remember the theme's own text color
                if(view.getTag() == null) view.setTag(view.getTextColors());
                if(rows.get(position).startsWith("❗")) view.setTextColor(Color.RED);
                else view.setTextColor((android.content.res.ColorStateList) view.getTag());
                return view;
            }
        };
        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext())
                .setTitle(online ? "Modlar" : "Modlar (internet yok)")
                .setAdapter(adapter, (d, which) -> modActions(profile, mods.get(which)))
                .setNegativeButton("Kapat", null);
        if(!updates.isEmpty()) builder.setPositiveButton("Hepsini güncelle", (d, w) -> updateMods(updates));
        builder.show();
    }

    private void modActions(ModTools.Profile profile, ModTools.Mod mod) {
        List<String> actions = new ArrayList<>(Arrays.asList(mod.enabled() ? "Kapat" : "Aç", "Sil"));
        if(mod.hasUpdate(profile)) actions.add("Güncelle");
        new AlertDialog.Builder(requireContext())
                .setTitle(mod.file.getName())
                .setItems(actions.toArray(new String[0]), (d, which) -> {
                    if(which == 0) {
                        String path = mod.file.getAbsolutePath();
                        File target = new File(mod.enabled() ? path + ".disabled" : path.substring(0, path.length() - 9));
                        if(!mod.file.renameTo(target)) status("Değiştirilemedi");
                        else showMods();
                    } else if(which == 1) {
                        new AlertDialog.Builder(requireContext())
                                .setMessage(mod.file.getName() + " silinsin mi?")
                                .setPositiveButton("Sil", (d2, w2) -> {
                                    if(mod.file.delete()) showMods();
                                    else status("Silinemedi");
                                })
                                .setNegativeButton(android.R.string.cancel, null).show();
                    } else updateMods(new ArrayList<>(Arrays.asList(mod)));
                }).show();
    }

    private void updateMods(List<ModTools.Mod> mods) {
        work("Güncelleniyor...", () -> {
            for(ModTools.Mod mod : mods) ModTools.update(mod);
            ui(() -> status(mods.size() + " mod güncellendi."));
        });
    }

    // ---- conflicts ----

    private void checkConflicts() {
        Instance instance = Instances.loadSelectedInstance();
        work("Modlar kontrol ediliyor...", () -> {
            ModTools.Profile profile = ModTools.profile(instance);
            List<ModTools.Mod> mods = ModTools.listMods(modsDir(instance));
            for(int i = mods.size() - 1; i >= 0; i--) {
                if(!mods.get(i).enabled()) mods.remove(i);
            }
            Set<String> problems = new LinkedHashSet<>();
            boolean online = true;
            try {
                ModTools.identify(mods, profile);
            } catch (Exception e) {
                online = false;
                problems.add("İnternet yok, Modrinth kontrolü yapılamadı.");
            }
            Map<String, String> projects = new HashMap<>();
            for(ModTools.Mod mod : mods) {
                if(!mod.known()) continue;
                if(!mod.compatible(profile)) problems.add("Uyumsuz sürüm: " + mod.file.getName());
                String other = projects.put(mod.current.optString("project_id"), mod.file.getName());
                if(other != null) problems.add("Aynı mod iki kez: " + other + " ve " + mod.file.getName());
            }
            boolean fabric = "fabric".equals(profile.loader) || "quilt".equals(profile.loader);
            for(ModTools.Mod mod : mods) {
                JSONArray dependencies = mod.known() ? mod.current.optJSONArray("dependencies") : null;
                for(int i = 0; dependencies != null && i < dependencies.length(); i++) {
                    JSONObject dependency = dependencies.getJSONObject(i);
                    String id = dependency.optString("project_id");
                    String type = dependency.optString("dependency_type");
                    if(type.equals("incompatible") && projects.containsKey(id))
                        problems.add("Çakışma: " + mod.file.getName() + " ile " + projects.get(id));
                    // Fabric mods are checked through their own metadata below
                    else if(!fabric && online && type.equals("required") && !dependency.isNull("project_id") && !projects.containsKey(id))
                        problems.add("Eksik olabilir: " + mod.file.getName() + " başka bir mod istiyor (modrinth.com/mod/" + id + ")");
                }
            }
            if(fabric) checkFabric(mods, problems);
            String text = problems.isEmpty() ? "Sorun bulunamadı." : android.text.TextUtils.join("\n\n", problems);
            ui(() -> {
                showHeader();
                info("Kontrol sonucu", text);
            });
        });
    }

    private static void checkFabric(List<ModTools.Mod> mods, Set<String> problems) throws Exception {
        Set<String> present = new HashSet<>(Arrays.asList("minecraft", "java", "fabricloader", "fabric-loader", "quilt_loader"));
        List<JSONObject> all = new ArrayList<>();
        Set<String> topLevel = new HashSet<>();
        for(ModTools.Mod mod : mods) {
            List<JSONObject> found = new ArrayList<>();
            try(InputStream input = new FileInputStream(mod.file)) {
                ModTools.readFabricJson(input, found, 0);
            }
            for(JSONObject json : found) {
                String id = json.optString("id");
                if(!json.optBoolean("trapNested") && !topLevel.add(id)) problems.add("Aynı mod iki kez: " + id);
                present.add(id);
                JSONArray provides = json.optJSONArray("provides");
                for(int i = 0; provides != null && i < provides.length(); i++) present.add(provides.getString(i));
            }
            all.addAll(found);
        }
        for(JSONObject json : all) {
            JSONObject depends = json.optJSONObject("depends");
            if(depends != null) {
                JSONArray names = depends.names();
                for(int i = 0; names != null && i < names.length(); i++) {
                    if(!present.contains(names.getString(i)))
                        problems.add("Eksik: " + json.optString("id") + " için " + names.getString(i) + " gerekli");
                }
            }
            JSONObject breaks = json.optJSONObject("breaks");
            if(breaks != null) {
                JSONArray names = breaks.names();
                for(int i = 0; names != null && i < names.length(); i++) {
                    if("*".equals(breaks.optString(names.getString(i))) && present.contains(names.getString(i)))
                        problems.add("Çakışma: " + json.optString("id") + " ile " + names.getString(i));
                }
            }
        }
    }

    // ---- version change ----

    private void chooseVersion() {
        ModTools.Profile profile = ModTools.profile(Instances.loadSelectedInstance());
        if(profile.loader != null && !profile.loader.equals("fabric") && !profile.loader.equals("quilt")) {
            info("Sürüm değiştir", "Forge/NeoForge profillerinde desteklenmiyor. Yeni sürüm için yeni profil oluştur.");
            return;
        }
        FabriclikeUtils utils = "quilt".equals(profile.loader) ? FabriclikeUtils.QUILT_UTILS : FabriclikeUtils.FABRIC_UTILS;
        work("Sürümler alınıyor...", () -> {
            FabricVersion[] versions = utils.downloadGameVersions();
            if(versions == null) throw new Exception("Sürüm listesi alınamadı");
            List<String> names = new ArrayList<>();
            for(FabricVersion version : versions) {
                if(version.stable) names.add(version.version);
            }
            ui(() -> {
                showHeader();
                new AlertDialog.Builder(requireContext()).setTitle("Yeni sürüm")
                        .setItems(names.toArray(new String[0]), (d, which) ->
                                changeVersion(utils, profile.loader, names.get(which)))
                        .show();
            });
        });
    }

    private void changeVersion(FabriclikeUtils utils, String loader, String game) {
        Instance instance = Instances.loadSelectedInstance();
        work("Sürüm değiştiriliyor, bekle...", () -> {
            String versionId = game;
            if(loader != null) {
                FabricVersion[] loaders = utils.downloadLoaderVersions(game);
                if(loaders == null || loaders.length == 0) throw new Exception("Bu sürüm için yükleyici yok");
                String chosen = loaders[0].version;
                for(FabricVersion version : loaders) {
                    if(version.stable) { chosen = version.version; break; }
                }
                versionId = utils.install(game, chosen);
                if(versionId == null) throw new Exception("Yükleyici kurulamadı");
            }
            // Shared files belong to other profiles too, so this profile gets its own copy first
            if(instance.sharedData) {
                ModTools.copyTree(instance.getGameDirectory(), instanceRoot());
                instance.sharedData = false;
            }
            instance.versionId = versionId;
            instance.write();

            ModTools.Profile profile = ModTools.profile(instance);
            profile.game = game;
            List<ModTools.Mod> mods = ModTools.listMods(modsDir(instance));
            int updated = 0, incompatible = 0;
            if(loader != null) {
                ModTools.identify(mods, profile);
                for(ModTools.Mod mod : mods) {
                    if(!mod.known() || mod.compatible(profile)) continue;
                    if(mod.latest != null) {
                        ModTools.update(mod);
                        updated++;
                    } else incompatible++;
                }
            }
            String text = "Yeni sürüm: " + game + "\nGüncellenen mod: " + updated
                    + "\nUyumlu sürümü olmayan (❗): " + incompatible
                    + (incompatible > 0 ? "\nOyuna girmeden önce Modlar'dan kapat." : "");
            ui(() -> {
                showHeader();
                info("Tamam", text);
            });
        });
    }

    // ---- clone, backup, restore ----

    private static Instance newProfile(String name, String versionId) throws Exception {
        return Instances.createInstance(i -> {
            i.name = name;
            i.versionId = versionId;
            i.sharedData = false;
        }, null);
    }

    private void cloneProfile() {
        Instance source = Instances.loadSelectedInstance();
        File root = instanceRoot();
        work("Kopyalanıyor...", () -> {
            String name = (source.name == null || source.name.isEmpty() ? source.versionId : source.name) + " (kopya)";
            Instance copy = newProfile(name, source.versionId);
            ModTools.copyTree(source.getGameDirectory(), copy.getGameDirectory());
            File icon = new File(root, "icon.webp");
            if(icon.isFile()) ModTools.copyTree(icon, new File(copy.getGameDirectory(), "icon.webp"));
            copy.icon = source.icon;
            copy.jvmArgs = source.jvmArgs;
            copy.argsMode = source.argsMode;
            copy.renderer = source.renderer;
            copy.selectedRuntime = source.selectedRuntime;
            copy.controlLayout = source.controlLayout;
            copy.write();
            ui(() -> status("Kopyalandı: " + name + "\nAşağıdaki sürüm listesinden seçebilirsin."));
        });
    }

    private void backup(Uri uri) {
        if(uri == null) return;
        Instance instance = Instances.loadSelectedInstance();
        work("Yedekleniyor, bekle...", () -> {
            try(OutputStream output = mApp.getContentResolver().openOutputStream(uri);
                ZipOutputStream zip = new ZipOutputStream(output)) {
                JSONObject info = new JSONObject().put("name", instance.name).put("versionId", instance.versionId);
                zip.putNextEntry(new ZipEntry("profile.json"));
                zip.write(info.toString().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                ModTools.addToZip(zip, instance.getGameDirectory(), "game");
            }
            ui(() -> status("Yedek kaydedildi."));
        });
    }

    private File toCache(Uri uri, String name) throws Exception {
        File file = new File(Tools.DIR_CACHE, name);
        try(InputStream input = mApp.getContentResolver().openInputStream(uri);
            OutputStream output = new FileOutputStream(file)) {
            ModTools.copy(input, output);
        }
        return file;
    }

    private void restore(Uri uri) {
        if(uri == null) return;
        work("Geri yükleniyor, bekle...", () -> {
            File file = toCache(uri, "restore.zip");
            try(ZipFile zip = new ZipFile(file)) {
                ZipEntry meta = zip.getEntry("profile.json");
                if(meta == null) throw new Exception("Bu bir Trap Launcher yedeği değil");
                JSONObject info = new JSONObject(new String(ModTools.readAll(zip.getInputStream(meta)), StandardCharsets.UTF_8));
                String versionId = info.optString("versionId", Instance.VERSION_LATEST_RELEASE);
                Instance copy = newProfile(info.optString("name") + " (yedek)", versionId);
                File target = copy.getGameDirectory();
                String base = target.getCanonicalPath() + File.separator;
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while(entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if(entry.isDirectory() || !entry.getName().startsWith("game/")) continue;
                    File out = new File(target, entry.getName().substring(5));
                    if(!out.getCanonicalPath().startsWith(base)) throw new Exception("Bozuk yedek");
                    File parent = out.getParentFile();
                    if(parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new Exception("Klasör açılamadı");
                    try(InputStream input = zip.getInputStream(entry); OutputStream output = new FileOutputStream(out)) {
                        ModTools.copy(input, output);
                    }
                }
            } finally {
                file.delete();
            }
            ui(() -> status("Yedek yeni bir profil olarak geri yüklendi."));
        });
    }

    // ---- modpacks ----

    private void importPack(Uri uri) {
        if(uri == null) return;
        work("Modpack kuruluyor, bekle...", () -> {
            File file = toCache(uri, "import.mrpack");
            new ModrinthApi().installLocalModpack("modpack", file, "");
            ui(() -> status("Modpack yeni profil olarak kuruldu."));
        });
    }

    private void exportPack(Uri uri) {
        if(uri == null) return;
        Instance instance = Instances.loadSelectedInstance();
        work("Modpack hazırlanıyor...", () -> {
            ModTools.Profile profile = ModTools.profile(instance);
            List<ModTools.Mod> mods = ModTools.listMods(modsDir(instance));
            for(int i = mods.size() - 1; i >= 0; i--) {
                if(!mods.get(i).enabled()) mods.remove(i);
            }
            ModTools.identify(mods, profile);

            JSONObject dependencies = new JSONObject().put("minecraft", profile.game);
            String id = profile.id;
            if("fabric".equals(profile.loader) || "quilt".equals(profile.loader)) {
                String prefix = profile.loader + "-loader-";
                dependencies.put(profile.loader + "-loader", id.substring(prefix.length(), id.length() - profile.game.length() - 1));
            } else if("forge".equals(profile.loader)) {
                dependencies.put("forge", id.substring(id.indexOf("forge-") + 6));
            } else if("neoforge".equals(profile.loader)) {
                dependencies.put("neoforge", id.substring(id.indexOf("neoforge-") + 9));
            }

            JSONArray files = new JSONArray();
            List<File> overrides = new ArrayList<>();
            for(ModTools.Mod mod : mods) {
                JSONObject remote = null;
                JSONArray list = mod.known() ? mod.current.optJSONArray("files") : null;
                for(int i = 0; list != null && i < list.length(); i++) {
                    if(mod.sha1.equals(list.getJSONObject(i).getJSONObject("hashes").optString("sha1"))) remote = list.getJSONObject(i);
                }
                if(remote == null) {
                    overrides.add(mod.file);
                    continue;
                }
                files.put(new JSONObject()
                        .put("path", "mods/" + mod.file.getName())
                        .put("hashes", remote.getJSONObject("hashes"))
                        .put("downloads", new JSONArray().put(remote.getString("url")))
                        .put("fileSize", mod.file.length()));
            }
            JSONObject index = new JSONObject().put("formatVersion", 1).put("game", "minecraft")
                    .put("versionId", "1.0.0")
                    .put("name", instance.name == null || instance.name.isEmpty() ? "Trap Modpack" : instance.name)
                    .put("files", files).put("dependencies", dependencies);

            try(OutputStream output = mApp.getContentResolver().openOutputStream(uri);
                ZipOutputStream zip = new ZipOutputStream(output)) {
                zip.putNextEntry(new ZipEntry("modrinth.index.json"));
                zip.write(index.toString().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                for(File mod : overrides) ModTools.addToZip(zip, mod, "overrides/mods/" + mod.getName());
                ModTools.addToZip(zip, new File(instance.getGameDirectory(), "config"), "overrides/config");
            }
            ui(() -> status("Modpack kaydedildi."));
        });
    }

    // ---- logs ----

    private static String tail(File file) throws Exception {
        try(RandomAccessFile input = new RandomAccessFile(file, "r")) {
            byte[] data = new byte[(int) Math.min(input.length(), 300_000)];
            input.seek(input.length() - data.length);
            input.readFully(data);
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    private void analyzeLog() {
        Instance instance = Instances.loadSelectedInstance();
        work("Log okunuyor...", () -> {
            File log = new File(Tools.DIR_GAME_HOME, "latestlog.txt");
            String text = log.isFile() ? tail(log) : "";
            File[] crashes = new File(instance.getGameDirectory(), "crash-reports").listFiles();
            File newest = null;
            for(int i = 0; crashes != null && i < crashes.length; i++) {
                if(newest == null || crashes[i].lastModified() > newest.lastModified()) newest = crashes[i];
            }
            // Only a crash report that belongs to the last run counts
            if(newest != null && newest.lastModified() >= log.lastModified() - 600_000) text += "\n" + tail(newest);

            String[][] rules = {
                    {"OutOfMemoryError", "Bellek yetmedi. Ayarlardan RAM miktarını artır veya mod sayısını azalt."},
                    {"UnsupportedClassVersionError", "Java sürümü uymuyor. Profil ayarından doğru Java'yı seç."},
                    {"Incompatible mods? found|ModResolutionException|Missing or unsupported mandatory dependencies", "Eksik veya uyumsuz mod var. 'Çakışma / bağımlılık kontrolü'nü çalıştır."},
                    {"[Dd]uplicate ?[Mm]ods?", "Aynı mod iki kez yüklenmiş. Birini sil."},
                    {"Mixin apply (for mod \\S+ )?failed|MixinApplyError|InvalidInjectionException", "Bir mod oyunla veya başka bir modla çakışıyor (Mixin hatası)."},
                    {"NoSuchMethodError|NoSuchFieldError|NoClassDefFoundError", "Bir modun sürümü yanlış ya da gerekli bir mod eksik."},
                    {"GLFW error|OpenGL error|EGL_BAD", "Grafik hatası. Profil ayarından başka bir renderer dene."},
                    {"SIGSEGV|SIGBUS", "Yerel çökme. Renderer veya Java sürümünü değiştirmeyi dene."}
            };
            StringBuilder result = new StringBuilder();
            for(String[] rule : rules) {
                if(Pattern.compile(rule[0]).matcher(text).find()) result.append("• ").append(rule[1]).append("\n\n");
            }
            Matcher suspect = Pattern.compile("from mod ([a-z0-9_\\-]+)").matcher(text);
            if(suspect.find()) result.append("• Şüpheli mod: ").append(suspect.group(1)).append("\n\n");
            if(result.length() == 0) result.append("Bilinen bir hata bulunamadı.\n\n");

            List<String> errors = new ArrayList<>();
            for(String line : text.split("\n")) {
                if(line.contains("Exception") || line.contains("ERROR") || line.contains("Caused by")) errors.add(line.trim());
            }
            if(!errors.isEmpty()) {
                result.append("Son hata satırları:\n");
                for(String line : errors.subList(Math.max(0, errors.size() - 8), errors.size())) result.append(line).append("\n");
            }
            String report = text.isEmpty() ? "Henüz log yok. Önce oyunu bir kez başlat." : result.toString();
            ui(() -> {
                showHeader();
                info("Analiz", report);
            });
        });
    }
}
