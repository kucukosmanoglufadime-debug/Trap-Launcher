package git.artdeell.mojo.fragments;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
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

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.authenticator.accounts.Accounts;
import git.artdeell.mojo.utils.DownloadUtils;

/** Uploads a new skin to the signed in Microsoft account */
public class SkinFragment extends Fragment {
    public static final String TAG = "SkinFragment";
    private static final String SKIN_URL = "https://api.minecraftservices.com/minecraft/profile/skins";

    private static final String PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile";
    private static final String CAPE_URL = PROFILE_URL + "/capes/active";

    private final ActivityResultLauncher<String> mPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::onPicked);

    private byte[] mSkin;
    private TextView mStatus;
    private SkinModelView mPreview;
    private Bitmap mPicked;
    private Button mUpload;
    private RadioButton mSlim;
    private Button mCape;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        Context context = inflater.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);

        ScrollView scroll = new ScrollView(context);
        scroll.setBackgroundResource(R.color.background_app);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        mStatus = new TextView(context);
        mStatus.setTextColor(Color.WHITE);
        root.addView(mStatus);

        mPreview = new SkinModelView(context);
        root.addView(mPreview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (300 * density)));

        Button pick = new Button(context);
        pick.setText("Skin seç (PNG)");
        root.addView(pick);

        RadioGroup models = new RadioGroup(context);
        RadioButton classic = new RadioButton(context);
        classic.setId(View.generateViewId());
        classic.setText("Klasik kol (Steve)");
        classic.setTextColor(Color.WHITE);
        mSlim = new RadioButton(context);
        mSlim.setId(View.generateViewId());
        mSlim.setText("İnce kol (Alex)");
        mSlim.setTextColor(Color.WHITE);
        models.addView(classic);
        models.addView(mSlim);
        models.check(classic.getId());
        root.addView(models);
        // A picked skin can be tried with both arm types before uploading
        models.setOnCheckedChangeListener((group, id) -> {
            if(mPicked != null) mPreview.setSkin(mPicked, mSlim.isChecked());
        });

        mUpload = new Button(context);
        mUpload.setText("Skini yükle");
        mUpload.setEnabled(false);
        root.addView(mUpload);

        mCape = new Button(context);
        mCape.setText("Pelerin seç");
        root.addView(mCape);
        mCape.setOnClickListener(v -> loadCapes());

        pick.setOnClickListener(v -> mPicker.launch("image/png"));
        mUpload.setOnClickListener(v -> upload());

        Account account = Accounts.getCurrent();
        if(!isMicrosoft(account)) {
            mStatus.setText("Skin değiştirmek için Microsoft hesabıyla giriş yap.");
            pick.setEnabled(false);
            mCape.setEnabled(false);
        } else {
            mStatus.setText("Hesap: " + account.username);
            showActive(account.accessToken);
        }
        return scroll;
    }

    private static boolean isMicrosoft(Account account) {
        return account != null && account.authType == AuthType.MICROSOFT && !account.isLocal();
    }

    private void onPicked(Uri uri) {
        if(uri == null || mStatus == null) return;
        try(InputStream input = requireContext().getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while((read = input.read(buffer)) != -1) {
                bytes.write(buffer, 0, read);
                if(bytes.size() > 100_000) throw new Exception("Dosya çok büyük, bu bir skin değil");
            }
            byte[] data = bytes.toByteArray();
            Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
            if(bitmap == null || bitmap.getWidth() != 64 || (bitmap.getHeight() != 64 && bitmap.getHeight() != 32))
                throw new Exception("Skin 64x64 veya 64x32 PNG olmalı");
            mSkin = data;
            mPicked = bitmap;
            mPreview.setSkin(bitmap, mSlim.isChecked());
            mUpload.setEnabled(true);
            mStatus.setText("Skin seçildi, kol tipini seçip yükle.");
        } catch (Exception e) {
            mStatus.setText(e.getMessage());
        }
    }

    private void upload() {
        Account account = Accounts.getCurrent();
        if(!isMicrosoft(account) || mSkin == null) return;
        String token = account.accessToken;
        String variant = mSlim.isChecked() ? "slim" : "classic";
        byte[] skin = mSkin;
        mUpload.setEnabled(false);
        mStatus.setText("Yükleniyor...");
        MojoApplication.sExecutorService.submit(() -> {
            String result;
            try {
                int code = send(token, variant, skin);
                if(code >= 200 && code < 300) result = "Skin değiştirildi! Oyunda görünmesi biraz sürebilir.";
                else if(code == 401) result = "Oturum süresi dolmuş. Oyunu bir kez başlat veya tekrar giriş yap.";
                else if(code == 429) result = "Çok sık denedin, bir dakika bekle.";
                else result = "Yüklenemedi (kod " + code + ")";
            } catch (Exception e) {
                result = "Yüklenemedi: " + e.getMessage();
            }
            String message = result;
            if(message.startsWith("Skin değiştirildi")) {
                mPicked = null;
                showActive(token);
            }
            Tools.runOnUiThread(() -> {
                if(!isAdded()) return;
                mStatus.setText(message);
                mUpload.setEnabled(true);
            });
        });
    }

    /** Shows the skin and cape the account is wearing right now */
    private void showActive(String token) {
        MojoApplication.sExecutorService.submit(() -> {
            try {
                JSONObject profile = new JSONObject(request("GET", PROFILE_URL, token, null));
                JSONObject skin = active(profile.optJSONArray("skins"));
                JSONObject cape = active(profile.optJSONArray("capes"));
                Bitmap skinImage = skin == null ? null : texture(skin.getString("url"));
                Bitmap capeImage = cape == null ? null : texture(cape.getString("url"));
                boolean slim = skin != null && "SLIM".equalsIgnoreCase(skin.optString("variant"));
                ui(() -> {
                    mPreview.setCape(capeImage);
                    // A skin picked meanwhile stays on the model
                    if(mPicked != null || skinImage == null) return;
                    mSlim.setChecked(slim);
                    if(!slim) ((RadioGroup) mSlim.getParent()).check(((RadioGroup) mSlim.getParent()).getChildAt(0).getId());
                    mPreview.setSkin(skinImage, slim);
                });
            } catch (Exception e) {
                ui(() -> mStatus.setText("Aktif skin alınamadı: " + e.getMessage()));
            }
        });
    }

    private static JSONObject active(JSONArray list) {
        for(int i = 0; list != null && i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if(item != null && "ACTIVE".equals(item.optString("state"))) return item;
        }
        return null;
    }

    private static Bitmap texture(String url) throws Exception {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        DownloadUtils.download(url.replace("http://", "https://"), stream);
        byte[] data = stream.toByteArray();
        return BitmapFactory.decodeByteArray(data, 0, data.length);
    }

    /** Lists the capes the account owns */
    private void loadCapes() {
        Account account = Accounts.getCurrent();
        if(!isMicrosoft(account)) return;
        String token = account.accessToken;
        mCape.setEnabled(false);
        mStatus.setText("Pelerinler alınıyor...");
        MojoApplication.sExecutorService.submit(() -> {
            try {
                JSONObject profile = new JSONObject(request("GET", PROFILE_URL, token, null));
                JSONArray capes = profile.optJSONArray("capes");
                List<String> names = new ArrayList<>();
                List<String> ids = new ArrayList<>();
                for(int i = 0; capes != null && i < capes.length(); i++) {
                    JSONObject cape = capes.getJSONObject(i);
                    String active = "ACTIVE".equals(cape.optString("state")) ? " (takılı)" : "";
                    names.add(cape.optString("alias", "Pelerin") + active);
                    ids.add(cape.getString("id"));
                }
                ui(() -> showCapes(token, names, ids));
            } catch (Exception e) {
                ui(() -> finishCape("Pelerinler alınamadı: " + e.getMessage()));
            }
        });
    }

    private void showCapes(String token, List<String> names, List<String> ids) {
        if(ids.isEmpty()) {
            finishCape("Bu hesapta hiç pelerin yok.");
            return;
        }
        finishCape("Bir pelerin seç.");
        names.add("Pelerinsiz");
        new AlertDialog.Builder(requireContext())
                .setItems(names.toArray(new String[0]), (d, which) ->
                        setCape(token, which < ids.size() ? ids.get(which) : null))
                .show();
    }

    private void setCape(String token, String capeId) {
        mCape.setEnabled(false);
        mStatus.setText("Pelerin değiştiriliyor...");
        MojoApplication.sExecutorService.submit(() -> {
            try {
                if(capeId == null) request("DELETE", CAPE_URL, token, null);
                else request("PUT", CAPE_URL, token, new JSONObject().put("capeId", capeId).toString());
                ui(() -> {
                    finishCape("Pelerin değiştirildi!");
                    showActive(token);
                });
            } catch (Exception e) {
                ui(() -> finishCape("Pelerin değiştirilemedi: " + e.getMessage()));
            }
        });
    }

    private void finishCape(String message) {
        mStatus.setText(message);
        mCape.setEnabled(true);
    }

    private void ui(Runnable action) {
        Tools.runOnUiThread(() -> {
            if(isAdded()) action.run();
        });
    }

    private static String request(String method, String url, String token, String json) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            if(json != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                try(DataOutputStream out = new DataOutputStream(connection.getOutputStream())) {
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = connection.getResponseCode();
            if(code == 401) throw new Exception("oturum süresi dolmuş, tekrar giriş yap");
            if(code < 200 || code >= 300) throw new Exception("kod " + code);
            try(InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int read;
                while((read = input.read(buffer)) != -1) bytes.write(buffer, 0, read);
                return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static int send(String token, String variant, byte[] skin) throws Exception {
        String boundary = "TrapLauncher" + System.currentTimeMillis();
        HttpURLConnection connection = (HttpURLConnection) new URL(SKIN_URL).openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            try(DataOutputStream out = new DataOutputStream(connection.getOutputStream())) {
                String head = "--" + boundary + "\r\n"
                        + "Content-Disposition: form-data; name=\"variant\"\r\n\r\n"
                        + variant + "\r\n"
                        + "--" + boundary + "\r\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\n"
                        + "Content-Type: image/png\r\n\r\n";
                out.write(head.getBytes(StandardCharsets.UTF_8));
                out.write(skin);
                out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            }
            return connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }
}
