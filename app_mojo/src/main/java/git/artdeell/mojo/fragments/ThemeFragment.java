package git.artdeell.mojo.fragments;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.view.Surface;
import android.view.TextureView;
import git.artdeell.mojo.MojoApplication;
import git.artdeell.mojo.Tools;
import android.graphics.ColorFilter;
import android.graphics.ImageDecoder;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.widget.SeekBar;
import androidx.appcompat.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

import git.artdeell.mojo.R;

/** Theme picker, and the code that paints the chosen theme over the launcher */
public class ThemeFragment extends Fragment {
    public static final String TAG = "ThemeFragment";

    private static final String[] NAMES = {"Gece mavisi", "Orman", "Mor", "Kızıl", "Simsiyah"};
    private static final int[] COLORS = {0xFF101A30, 0xFF10241A, 0xFF22143A, 0xFF2E1012, 0xFF000000};
    // Translucent, so the theme shows through the top and bottom bars
    private static final int BAR = 0x66000000;
    // Calm button colors that match the backgrounds above
    private static final int[] ACCENTS = {0xE62F4A7A, 0xE62F5D45, 0xE64E3A78, 0xE67A333A, 0xE6383838};
    private static final int IMAGE_ACCENT = 0xD9333A48;

    // Opens the Files app, which lists pictures, GIFs and videos together
    private final ActivityResultLauncher<String[]> mPicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onPicked);

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("trap_theme", Context.MODE_PRIVATE);
    }

    private static File imageFile(Context context) {
        return new File(context.getFilesDir(), "trap_theme.img");
    }

    /** Chosen background with the animation on top, or null for the default look */
    private static Drawable decorated(Context context) {
        if(!active(context)) return null;
        Drawable base = background(context);
        if(base == null) base = new ColorDrawable(context.getResources().getColor(R.color.background_app));
        String anim = prefs(context).getString("anim", "");
        if(anim.isEmpty()) return base;
        return new LayerDrawable(new Drawable[]{base, new Effect(anim.equals("particles"))});
    }

    /** Draws a moving layer. The next frame is only requested while it is being drawn. */
    private static class Effect extends Drawable {
        private final boolean mParticles;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Runnable mNextFrame = this::invalidateSelf;

        Effect(boolean particles) {
            mParticles = particles;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            long time = SystemClock.uptimeMillis();
            int width = getBounds().width();
            int height = getBounds().height();
            if(mParticles) {
                mPaint.setColor(0x66FFFFFF);
                for(int i = 0; i < 40; i++) {
                    float speed = 0.02f + (i % 5) * 0.008f;
                    float x = (i * 97 % 101) / 101f * width;
                    float y = (time * speed + i * 211) % (height + 20) - 10;
                    canvas.drawCircle(x, y, 2 + i % 4 * 1.5f, mPaint);
                }
            } else {
                float[] hsv = {(time % 36000) / 100f, 0.7f, 0.8f};
                canvas.drawColor(Color.HSVToColor(0x38, hsv));
            }
            scheduleSelf(mNextFrame, time + 40);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(@Nullable ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Animated GIFs need Android 9, older phones show them as a still picture */
    private static Drawable animatedImage(Context context) {
        if(Build.VERSION.SDK_INT < 28) return null;
        try {
            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            Drawable drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(imageFile(context)),
                    (decoder, info, source) -> {
                        float scale = Math.max((float) metrics.widthPixels / info.getSize().getWidth(),
                                (float) metrics.heightPixels / info.getSize().getHeight());
                        // Large pictures are shrunk, small ones are left alone
                        scale = Math.min(1f, scale);
                        int width = Math.max(1, Math.round(info.getSize().getWidth() * scale));
                        int height = Math.max(1, Math.round(info.getSize().getHeight() * scale));
                        decoder.setTargetSize(width, height);
                        float screen = (float) metrics.widthPixels / metrics.heightPixels;
                        int cropWidth = Math.max(1, Math.min(width, Math.round(height * screen)));
                        int cropHeight = Math.max(1, Math.min(height, Math.round(width / screen)));
                        int left = (width - cropWidth) / 2;
                        int top = (height - cropHeight) / 2;
                        decoder.setCrop(new Rect(left, top, left + cropWidth, top + cropHeight));
                    });
            if(!(drawable instanceof AnimatedImageDrawable)) return null;
            drawable.setColorFilter(0xFF808080, PorterDuff.Mode.MULTIPLY);
            ((AnimatedImageDrawable) drawable).start();
            return drawable;
        } catch (Exception e) {
            return null;
        }
    }

    /** The themed background, or null for the default look */
    private static Drawable background(Context context) {
        String theme = prefs(context).getString("theme", "");
        if(theme.equals("custom")) return new ColorDrawable(prefs(context).getInt("background", 0xFF101A30));
        // The video is a view of its own, nothing may be painted over it here
        if(theme.equals("video")) return new ColorDrawable(Color.TRANSPARENT);
        if(theme.equals("image")) {
            Drawable animated = animatedImage(context);
            if(animated != null) return animated;
            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(imageFile(context).getAbsolutePath(), options);
            options.inSampleSize = Math.max(1, Math.min(options.outWidth / metrics.widthPixels,
                    options.outHeight / metrics.heightPixels));
            options.inJustDecodeBounds = false;
            Bitmap bitmap = BitmapFactory.decodeFile(imageFile(context).getAbsolutePath(), options);
            if(bitmap == null) return null;
            // Crop to the screen shape so the picture is not stretched
            float screen = (float) metrics.widthPixels / metrics.heightPixels;
            int width = Math.max(1, Math.min(bitmap.getWidth(), Math.round(bitmap.getHeight() * screen)));
            int height = Math.max(1, Math.min(bitmap.getHeight(), Math.round(bitmap.getWidth() / screen)));
            bitmap = Bitmap.createBitmap(bitmap, (bitmap.getWidth() - width) / 2,
                    (bitmap.getHeight() - height) / 2, width, height);
            BitmapDrawable drawable = new BitmapDrawable(context.getResources(), bitmap);
            // Darkened so white text stays readable
            drawable.setColorFilter(0xFF808080, PorterDuff.Mode.MULTIPLY);
            return drawable;
        }
        for(int i = 0; i < NAMES.length; i++) {
            if(NAMES[i].equals(theme)) return new ColorDrawable(COLORS[i]);
        }
        return null;
    }

    private static boolean active(Context context) {
        SharedPreferences prefs = prefs(context);
        return !prefs.getString("theme", "").isEmpty() || !prefs.getString("anim", "").isEmpty();
    }

    private static boolean custom(Context context) {
        return "custom".equals(prefs(context).getString("theme", ""));
    }

    /** Color of the line under the top bar */
    public static int lineColor(Context context) {
        if(custom(context)) return prefs(context).getInt("line", 0xFF91DFFB);
        int index = themeIndex(context);
        if(index < 0) return context.getResources().getColor(R.color.minebutton_color);
        // A lighter shade of the theme's button color
        float[] hsv = new float[3];
        Color.colorToHSV(ACCENTS[index] | 0xFF000000, hsv);
        hsv[2] = Math.min(1f, hsv[2] + 0.3f);
        return Color.HSVToColor(hsv);
    }

    private static int themeIndex(Context context) {
        String theme = prefs(context).getString("theme", "");
        for(int i = 0; i < NAMES.length; i++) {
            if(NAMES[i].equals(theme)) return i;
        }
        return -1;
    }

    private static int accent(Context context) {
        if(custom(context)) return prefs(context).getInt("button", IMAGE_ACCENT);
        int index = themeIndex(context);
        return index < 0 ? IMAGE_ACCENT : ACCENTS[index];
    }

    public static void applyWindow(View content) {
        Context context = content.getContext();
        View menu = content.findViewById(R.id.menu_button);
        // Continues the account bar's line under the menu button
        if(menu != null) menu.setBackground(underline(context, Color.TRANSPARENT));
        Drawable background = decorated(context);
        if(background == null) {
            // Same color as the top bar, so the menu button has no black box
            content.setBackgroundResource(R.color.background_status_bar);
            return;
        }
        content.setBackground(background);
        clear(content, content);
        if("video".equals(prefs(context).getString("theme", ""))) attachVideo(content);
        if(menu != null) menu.setBackground(underline(context, BAR));
    }

    private static Drawable underline(Context context, int color) {
        Paint paint = new Paint();
        paint.setColor(lineColor(context));
        int height = context.getResources().getDimensionPixelOffset(R.dimen._2sdp);
        return new ColorDrawable(color) {
            @Override
            public void draw(@NonNull Canvas canvas) {
                super.draw(canvas);
                canvas.drawRect(getBounds().left, getBounds().bottom - height,
                        getBounds().right, getBounds().bottom, paint);
            }
        };
    }

    /** The side menu floats over the screen, so it needs a solid color */
    public static void applyMenu(View panel) {
        Context context = panel.getContext();
        if(!active(context)) return;
        clear(panel, panel);
        int index = themeIndex(context);
        if(custom(context)) panel.setBackgroundColor(prefs(context).getInt("background", 0xFF101A30));
        else panel.setBackgroundColor(index < 0 ? 0xFF1C202A : COLORS[index]);
    }

    /** Removes the default colors of a screen so the window background is visible */
    public static void applyScreen(View view) {
        if(view == null || prefs(view.getContext()).getString("theme", "").isEmpty()
                && prefs(view.getContext()).getString("anim", "").isEmpty()) return;
        clear(view, null);
    }

    private static void clear(View view, View skip) {
        if(view != skip && view.getBackground() instanceof ColorDrawable) {
            int color = ((ColorDrawable) view.getBackground()).getColor();
            Context context = view.getContext();
            if(color == context.getResources().getColor(R.color.background_app)) {
                view.setBackgroundColor(Color.TRANSPARENT);
            } else if(color == context.getResources().getColor(R.color.background_status_bar)
                    || color == context.getResources().getColor(R.color.background_bottom_bar)) {
                view.setBackgroundColor(BAR);
            }
        }
        if(view instanceof Button && !(view instanceof CompoundButton) && view.getBackground() != null) {
            view.getBackground().mutate().setColorFilter(accent(view.getContext()), PorterDuff.Mode.SRC_ATOP);
        }
        if(view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for(int i = 0; i < group.getChildCount(); i++) clear(group.getChildAt(i), skip);
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        Context context = inflater.getContext();
        int pad = (int) (12 * context.getResources().getDisplayMetrics().density);
        ScrollView scroll = new ScrollView(context);
        scroll.setBackgroundResource(R.color.background_app);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView title = new TextView(context);
        title.setText("Tema seç");
        title.setTextSize(18);
        title.setTextColor(Color.WHITE);
        root.addView(title);

        add(root, "Varsayılan", () -> {
            prefs(requireContext()).edit().putString("anim", "").apply();
            select("");
        });
        for(String name : NAMES) add(root, name, () -> select(name));
        add(root, "Resim, GIF veya video seç", () -> mPicker.launch(new String[]{"image/*", "video/*"}));
        add(root, "Kendi temanı oluştur", this::showEditor);
        add(root, "Hareket: yağan parçacıklar", () -> animate("particles"));
        add(root, "Hareket: değişen renkler", () -> animate("colors"));
        add(root, "Hareketi kapat", () -> animate(""));
        return scroll;
    }

    private void add(LinearLayout root, String text, Runnable action) {
        Button button = new Button(root.getContext());
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(v -> action.run());
        root.addView(button);
    }

    private void select(String theme) {
        prefs(requireContext()).edit().putString("theme", theme).apply();
        requireActivity().recreate();
    }

    private void animate(String anim) {
        prefs(requireContext()).edit().putString("anim", anim).apply();
        requireActivity().recreate();
    }

    private void showEditor() {
        Context context = requireContext();
        SharedPreferences prefs = prefs(context);
        int pad = (int) (12 * context.getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        int[] colors = {
                prefs.getInt("background", 0xFF101A30),
                prefs.getInt("button", 0xFF2F4A7A),
                prefs.getInt("line", 0xFF91DFFB)
        };
        addColor(root, "Arka plan", colors, 0, 0.5f);
        addColor(root, "Butonlar", colors, 1, 0.8f);
        addColor(root, "Üst çizgi", colors, 2, 1f);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(root);
        new AlertDialog.Builder(context).setTitle("Kendi teman").setView(scroll)
                .setPositiveButton("Kaydet", (d, w) -> {
                    prefs.edit().putInt("background", colors[0]).putInt("button", colors[1])
                            .putInt("line", colors[2]).apply();
                    select("custom");
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    /** Hue, saturation and brightness sliders with a live preview strip */
    private void addColor(LinearLayout root, String name, int[] colors, int slot, float maxBrightness) {
        Context context = root.getContext();
        TextView label = new TextView(context);
        label.setText(name + " (renk, canlılık, parlaklık)");
        root.addView(label);
        View preview = new View(context);
        preview.setBackgroundColor(colors[slot]);
        root.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (28 * context.getResources().getDisplayMetrics().density)));
        float[] hsv = new float[3];
        Color.colorToHSV(colors[slot], hsv);
        int[] max = {360, 100, 100};
        int[] start = {(int) hsv[0], (int) (hsv[1] * 100), Math.min(100, Math.round(hsv[2] / maxBrightness * 100))};
        for(int i = 0; i < 3; i++) {
            int part = i;
            SeekBar bar = new SeekBar(context);
            bar.setMax(max[i]);
            bar.setProgress(start[i]);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if(!fromUser) return;
                    if(part == 0) hsv[0] = progress;
                    else if(part == 1) hsv[1] = progress / 100f;
                    else hsv[2] = progress / 100f * maxBrightness;
                    colors[slot] = Color.HSVToColor(hsv);
                    preview.setBackgroundColor(colors[slot]);
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
            root.addView(bar);
        }
    }

    private void onPicked(Uri uri) {
        if(uri == null) return;
        Context context = requireContext().getApplicationContext();
        String type = context.getContentResolver().getType(uri);
        boolean video = type != null && type.startsWith("video/");
        Toast.makeText(context, "Arka plan hazırlanıyor...", Toast.LENGTH_SHORT).show();
        // Videos can be big, so the copy runs in the background
        MojoApplication.sExecutorService.submit(() -> {
            File part = new File(context.getFilesDir(), "trap_theme.part");
            String error = null;
            try(InputStream input = context.getContentResolver().openInputStream(uri);
                OutputStream output = new FileOutputStream(part)) {
                byte[] buffer = new byte[16384];
                long total = 0;
                int read;
                while((read = input.read(buffer)) != -1) {
                    total += read;
                    if(total > 100L * 1024 * 1024) throw new Exception("Dosya 100 MB'tan büyük");
                    output.write(buffer, 0, read);
                }
            } catch (Exception e) {
                error = e.getMessage();
            }
            if(error == null && !part.renameTo(imageFile(context))) error = "Dosya kaydedilemedi";
            if(error != null) part.delete();
            String message = error;
            Tools.runOnUiThread(() -> {
                if(message != null) Toast.makeText(context, "Açılamadı: " + message, Toast.LENGTH_LONG).show();
                else {
                    prefs(context).edit().putString("theme", video ? "video" : "image").apply();
                    if(getActivity() != null) getActivity().recreate();
                }
            });
        });
    }

    /** Plays the chosen video, muted and looping, behind the whole launcher */
    private static void attachVideo(View content) {
        if(!(content.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) content.getParent();
        Context context = content.getContext();
        TextureView video = new TextureView(context);
        video.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            private MediaPlayer mPlayer;
            private Surface mSurface;

            @Override
            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture texture, int width, int height) {
                try {
                    mPlayer = new MediaPlayer();
                    mSurface = new Surface(texture);
                    mPlayer.setDataSource(imageFile(context).getAbsolutePath());
                    mPlayer.setSurface(mSurface);
                    mPlayer.setLooping(true);
                    mPlayer.setVolume(0, 0);
                    mPlayer.setOnVideoSizeChangedListener((player, w, h) -> crop(video, w, h));
                    mPlayer.setOnPreparedListener(MediaPlayer::start);
                    mPlayer.prepareAsync();
                } catch (Exception e) {
                    release();
                    Toast.makeText(context, "Video oynatılamadı", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture texture, int width, int height) {
                if(mPlayer != null) crop(video, mPlayer.getVideoWidth(), mPlayer.getVideoHeight());
            }

            // Happens when the launcher is no longer on screen, for example while playing
            @Override
            public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture texture) {
                release();
                return true;
            }

            @Override public void onSurfaceTextureUpdated(@NonNull SurfaceTexture texture) {}

            private void release() {
                if(mPlayer != null) mPlayer.release();
                if(mSurface != null) mSurface.release();
                mPlayer = null;
                mSurface = null;
            }
        });
        View dim = new View(context);
        dim.setBackgroundColor(0x80000000);
        ViewGroup.LayoutParams full = new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        parent.addView(video, 0, full);
        parent.addView(dim, 1, full);
    }

    /** Fills the screen without stretching the picture */
    private static void crop(TextureView view, int videoWidth, int videoHeight) {
        int width = view.getWidth();
        int height = view.getHeight();
        if(videoWidth <= 0 || videoHeight <= 0 || width <= 0 || height <= 0) return;
        float scale = Math.max((float) width / videoWidth, (float) height / videoHeight);
        Matrix matrix = new Matrix();
        matrix.setScale(videoWidth * scale / width, videoHeight * scale / height, width / 2f, height / 2f);
        view.setTransform(matrix);
    }
}
