package git.artdeell.mojo.fragments;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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

    private final ActivityResultLauncher<String> mPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::onPicked);

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("trap_theme", Context.MODE_PRIVATE);
    }

    private static File imageFile(Context context) {
        return new File(context.getFilesDir(), "trap_theme.img");
    }

    /** The themed background, or null for the default look */
    private static Drawable background(Context context) {
        String theme = prefs(context).getString("theme", "");
        if(theme.equals("image")) {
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

    private static int themeIndex(Context context) {
        String theme = prefs(context).getString("theme", "");
        for(int i = 0; i < NAMES.length; i++) {
            if(NAMES[i].equals(theme)) return i;
        }
        return -1;
    }

    private static int accent(Context context) {
        int index = themeIndex(context);
        return index < 0 ? IMAGE_ACCENT : ACCENTS[index];
    }

    public static void applyWindow(View content) {
        Context context = content.getContext();
        View menu = content.findViewById(R.id.menu_button);
        Drawable background = background(context);
        if(background == null) {
            // Same color as the top bar, so the menu button has no black box
            content.setBackgroundResource(R.color.background_status_bar);
            return;
        }
        content.setBackground(background);
        clear(content, content);
        if(menu != null) menu.setBackgroundColor(BAR);
    }

    /** The side menu floats over the screen, so it needs a solid color */
    public static void applyMenu(View panel) {
        Context context = panel.getContext();
        if(prefs(context).getString("theme", "").isEmpty()) return;
        clear(panel, panel);
        int index = themeIndex(context);
        panel.setBackgroundColor(index < 0 ? 0xFF1C202A : COLORS[index]);
    }

    /** Removes the default colors of a screen so the window background is visible */
    public static void applyScreen(View view) {
        if(view == null || prefs(view.getContext()).getString("theme", "").isEmpty()) return;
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

        add(root, "Varsayılan", () -> select(""));
        for(String name : NAMES) add(root, name, () -> select(name));
        add(root, "Galeriden arka plan resmi", () -> mPicker.launch("image/*"));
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

    private void onPicked(Uri uri) {
        if(uri == null) return;
        Context context = requireContext();
        try(InputStream input = context.getContentResolver().openInputStream(uri);
            OutputStream output = new FileOutputStream(imageFile(context))) {
            ModTools.copy(input, output);
            select("image");
        } catch (Exception e) {
            Toast.makeText(context, "Resim açılamadı", Toast.LENGTH_SHORT).show();
        }
    }
}
