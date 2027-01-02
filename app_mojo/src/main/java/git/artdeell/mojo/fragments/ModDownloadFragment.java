package git.artdeell.mojo.fragments;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.instances.Instance;
import git.artdeell.mojo.instances.Instances;
import git.artdeell.mojo.tasks.mojson.MoJsonExtras;
import git.artdeell.mojo.utils.DownloadUtils;

/** Searches Modrinth and installs mods into the selected instance */
public class ModDownloadFragment extends Fragment {
    public static final String TAG = "ModDownloadFragment";
    private static final String API = "https://api.modrinth.com/v2";

    private final List<String> mRows = new ArrayList<>();
    private final List<String> mIds = new ArrayList<>();
    private final List<String> mIconUrls = new ArrayList<>();
    private final Map<String, Bitmap> mIcons = new HashMap<>();
    private final Set<String> mRequestedIcons = new HashSet<>();
    private ArrayAdapter<String> mAdapter;
    private TextView mStatus;
    private File mModsDir;
    private String mLoader;
    private String mGameVersion;
    private boolean mBusy;
    private static final int PAGE = 20;
    private boolean mPacks;
    private boolean mPvp;
    private String mQuery = "";
    private int mPage;
    private int mTotal;
    private Button mPrevious;
    private Button mNext;
    private TextView mPageText;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        Context context = inflater.getContext();
        int pad = (int) (12 * context.getResources().getDisplayMetrics().density);
        Bundle args = getArguments();
        mPacks = args != null && args.getBoolean("packs");
        mPvp = args != null && args.getBoolean("pvp");

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundResource(R.color.background_app);

        mStatus = new TextView(context);
        mStatus.setTextColor(Color.WHITE);
        root.addView(mStatus);

        LinearLayout searchRow = new LinearLayout(context);
        EditText query = new EditText(context);
        query.setHint(mPacks ? "Kaynak paketi ara..." : "Mod ara...");
        query.setSingleLine(true);
        query.setTextColor(Color.WHITE);
        query.setHintTextColor(Color.GRAY);
        searchRow.addView(query, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button search = new Button(context);
        search.setText("Ara");
        searchRow.addView(search);
        root.addView(searchRow);

        ListView list = new ListView(context);
        mAdapter = new ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, mRows) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                view.setTextColor(Color.WHITE);
                view.setTextSize(14);
                showIcon(view, mIconUrls.get(position));
                return view;
            }
        };
        list.setAdapter(mAdapter);
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout pages = new LinearLayout(context);
        mPrevious = new Button(context);
        mPrevious.setText("◀ Geri");
        mPageText = new TextView(context);
        mPageText.setTextColor(Color.WHITE);
        mPageText.setGravity(android.view.Gravity.CENTER);
        mNext = new Button(context);
        mNext.setText("İleri ▶");
        pages.addView(mPrevious);
        pages.addView(mPageText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        pages.addView(mNext);
        root.addView(pages);
        mPrevious.setEnabled(false);
        mNext.setEnabled(false);
        mPrevious.setOnClickListener(v -> { mPage--; search(mQuery); });
        mNext.setOnClickListener(v -> { mPage++; search(mQuery); });

        if(readInstance()) {
            search.setOnClickListener(v -> { mPage = 0; search(query.getText().toString()); });
            list.setOnItemClickListener((parent, view, position, id) -> confirm(position));
            search("");
        } else {
            search.setEnabled(false);
        }
        return root;
    }

    private boolean readInstance() {
        Instance instance = Instances.loadSelectedInstance();
        if(instance == null || instance.versionId == null) {
            mStatus.setText("Önce bir profil oluştur ve oyunu bir kez başlat.");
            return false;
        }
        if(mPacks) {
            // Resource packs work on every profile, modded or not
            mGameVersion = ModTools.profile(instance).game;
            mModsDir = new File(instance.getGameDirectory(), "resourcepacks");
            mStatus.setText(header());
            return true;
        }
        String id = MoJsonExtras.normalizeVersionId(instance.versionId);
        String lower = id.toLowerCase();
        if(lower.contains("neoforge")) mLoader = "neoforge";
        else if(lower.contains("forge")) mLoader = "forge";
        else if(lower.contains("quilt")) mLoader = "quilt";
        else if(lower.contains("fabric")) mLoader = "fabric";
        else {
            mStatus.setText("Seçili profil modsuz (" + id + "). Fabric veya Forge profili seç.");
            return false;
        }
        try {
            // Loader profiles name their Minecraft version in inheritsFrom
            String json = Tools.read(Tools.DIR_HOME_VERSION + "/" + id + "/" + id + ".json");
            mGameVersion = new JSONObject(json).getString("inheritsFrom");
        } catch (Exception e) {
            mStatus.setText("Sürüm okunamadı. Bu profille oyunu bir kez başlat, sonra tekrar dene.");
            return false;
        }
        mModsDir = new File(instance.getGameDirectory(), "mods");
        mStatus.setText(header());
        return true;
    }

    private String header() {
        if(mPacks) return (mPvp ? "PvP paketleri " : "Survival paketleri ") + mGameVersion;
        return "Profil: " + mLoader + " " + mGameVersion;
    }

    private String loaderFilter() {
        if(mPacks) return "[\"minecraft\"]";
        // Quilt can also load Fabric mods
        if(mLoader.equals("quilt")) return "[\"quilt\",\"fabric\"]";
        return "[\"" + mLoader + "\"]";
    }

    private static String encode(String text) throws Exception {
        return URLEncoder.encode(text, "UTF-8");
    }

    private void ui(Runnable action) {
        Tools.runOnUiThread(() -> {
            if(isAdded()) action.run();
        });
    }

    private void search(String text) {
        mQuery = text;
        int offset = mPage * PAGE;
        mPrevious.setEnabled(false);
        mNext.setEnabled(false);
        mStatus.setText(header() + " - aranıyor...");
        MojoApplication.sExecutorService.submit(() -> {
            try {
                String type;
                if(mPacks) {
                    type = "[\"project_type:resourcepack\"]" + (mPvp ? ",[\"categories:combat\"]" : "");
                } else {
                    String categories = "quilt".equals(mLoader)
                            ? "[\"categories:quilt\",\"categories:fabric\"]"
                            : "[\"categories:" + mLoader + "\"]";
                    type = "[\"project_type:mod\"]," + categories;
                }
                String facets = "[" + type + ",[\"versions:" + mGameVersion + "\"]]";
                JSONObject response = new JSONObject(DownloadUtils.downloadString(API + "/search?limit=" + PAGE
                        + "&offset=" + offset + "&query=" + encode(text) + "&facets=" + encode(facets)));
                JSONArray hits = response.getJSONArray("hits");
                int total = response.optInt("total_hits");
                List<String> rows = new ArrayList<>();
                List<String> ids = new ArrayList<>();
                List<String> icons = new ArrayList<>();
                for(int i = 0; i < hits.length(); i++) {
                    JSONObject hit = hits.getJSONObject(i);
                    rows.add(hit.getString("title") + "\n" + hit.optString("description"));
                    ids.add(hit.getString("project_id"));
                    icons.add(hit.isNull("icon_url") ? "" : hit.optString("icon_url"));
                }
                ui(() -> {
                    mRows.clear();
                    mRows.addAll(rows);
                    mIds.clear();
                    mIds.addAll(ids);
                    mIconUrls.clear();
                    mIconUrls.addAll(icons);
                    mAdapter.notifyDataSetChanged();
                    mTotal = total;
                    mPageText.setText("Sayfa " + (mPage + 1) + " / " + Math.max(1, (mTotal + PAGE - 1) / PAGE));
                    mPrevious.setEnabled(mPage > 0);
                    mNext.setEnabled(offset + PAGE < mTotal);
                    mStatus.setText(header() + (rows.isEmpty() ? " - sonuç yok" : " - indirmek için dokun"));
                });
            } catch (Exception e) {
                ui(() -> {
                    mStatus.setText("Arama başarısız: " + e.getMessage());
                    // Let the person move back or retry
                    mPrevious.setEnabled(mPage > 0);
                    mNext.setEnabled(offset + PAGE < mTotal);
                });
            }
        });
    }

    private void showIcon(TextView view, String url) {
        float density = view.getResources().getDisplayMetrics().density;
        int size = (int) (48 * density);
        Bitmap bitmap = mIcons.get(url);
        Drawable icon = bitmap == null ? new ColorDrawable(Color.DKGRAY) : new BitmapDrawable(view.getResources(), bitmap);
        icon.setBounds(0, 0, size, size);
        view.setCompoundDrawables(icon, null, null, null);
        view.setCompoundDrawablePadding((int) (12 * density));
        if(url.isEmpty() || !mRequestedIcons.add(url)) return;
        MojoApplication.sExecutorService.submit(() -> {
            Bitmap loaded = loadIcon(url, size);
            if(loaded != null) ui(() -> {
                mIcons.put(url, loaded);
                mAdapter.notifyDataSetChanged();
            });
        });
    }

    private static Bitmap loadIcon(String url, int size) {
        try {
            ByteArrayOutputStream stream = new ByteArrayOutputStream();
            DownloadUtils.download(url, stream);
            byte[] data = stream.toByteArray();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            options.inSampleSize = Math.max(1, Math.max(options.outWidth, options.outHeight) / size);
            options.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (Exception e) {
            // The grey placeholder stays
            return null;
        }
    }

    private void confirm(int position) {
        if(mBusy) return;
        String projectId = mIds.get(position);
        new AlertDialog.Builder(requireContext())
                .setMessage(mRows.get(position) + "\n\nİndirilsin mi?")
                .setPositiveButton("İndir", (d, w) -> install(projectId))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void install(String projectId) {
        mBusy = true;
        mStatus.setText("İndiriliyor...");
        MojoApplication.sExecutorService.submit(() -> {
            try {
                List<JSONObject> files = new ArrayList<>();
                resolve(projectId, null, new HashSet<>(), files);
                for(JSONObject file : files) {
                    File target = new File(mModsDir, new File(file.getString("filename")).getName());
                    if(target.exists()) continue;
                    File part = new File(mModsDir, target.getName() + ".part");
                    DownloadUtils.downloadFile(file.getString("url"), part);
                    if(!part.renameTo(target)) throw new Exception("Dosya kaydedilemedi");
                }
                ui(() -> mStatus.setText(mPacks
                        ? "İndirildi. Oyunda Seçenekler → Kaynak Paketleri'nden aç."
                        : "Kuruldu (" + files.size() + " dosya, gerekli modlar dahil)"));
            } catch (Exception e) {
                ui(() -> mStatus.setText("İndirme başarısız: " + e.getMessage()));
            } finally {
                ui(() -> mBusy = false);
            }
        });
    }

    /** Collects the file of a mod and of every mod it requires */
    private void resolve(String projectId, String versionId, Set<String> seen, List<JSONObject> files) throws Exception {
        JSONObject version;
        if(versionId != null && projectId == null) {
            version = new JSONObject(DownloadUtils.downloadString(API + "/version/" + versionId));
            projectId = version.getString("project_id");
            if(!seen.add(projectId)) return;
        } else {
            if(!seen.add(projectId)) return;
            JSONArray versions = new JSONArray(DownloadUtils.downloadString(API + "/project/" + projectId
                    + "/version?loaders=" + encode(loaderFilter())
                    + "&game_versions=" + encode("[\"" + mGameVersion + "\"]")));
            if(versions.length() == 0) throw new Exception("Bu sürüm için uygun dosya yok");
            version = versions.getJSONObject(0);
            for(int i = 0; i < versions.length(); i++) {
                if("release".equals(versions.getJSONObject(i).optString("version_type"))) {
                    version = versions.getJSONObject(i);
                    break;
                }
            }
        }

        JSONArray list = version.getJSONArray("files");
        JSONObject file = list.getJSONObject(0);
        for(int i = 0; i < list.length(); i++) {
            if(list.getJSONObject(i).optBoolean("primary")) file = list.getJSONObject(i);
        }
        files.add(file);

        JSONArray dependencies = version.optJSONArray("dependencies");
        if(dependencies == null) return;
        for(int i = 0; i < dependencies.length(); i++) {
            JSONObject dependency = dependencies.getJSONObject(i);
            if(!"required".equals(dependency.optString("dependency_type"))) continue;
            String depProject = dependency.isNull("project_id") ? null : dependency.optString("project_id");
            String depVersion = dependency.isNull("version_id") ? null : dependency.optString("version_id");
            if(depProject != null) resolve(depProject, null, seen, files);
            else if(depVersion != null) resolve(null, depVersion, seen, files);
        }
    }
}
