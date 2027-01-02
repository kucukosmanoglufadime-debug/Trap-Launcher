package git.artdeell.mojo.fragments;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A Minecraft player drawn as textured boxes, rotated by dragging */
public class SkinModelView extends View {
    // Corners of each face as x, y, z signs: top left, top right, bottom left
    private static final int[][] CORNERS = {
            {-1, 1, 1, 1, 1, 1, -1, -1, 1},     // front
            {1, 1, -1, -1, 1, -1, 1, -1, -1},   // back
            {-1, 1, -1, -1, 1, 1, -1, -1, -1},  // player's right
            {1, 1, 1, 1, 1, -1, 1, -1, 1},      // player's left
            {-1, 1, -1, 1, 1, -1, -1, 1, 1},    // top
            {-1, -1, 1, 1, -1, 1, -1, -1, -1}   // bottom
    };
    private static final int[][] NORMALS = {
            {0, 0, 1}, {0, 0, -1}, {-1, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, -1, 0}
    };

    private static class Part {
        float x, y, z, w, h, d, inflate;
        int u, v, overlayU = -1, overlayV;
        boolean cape;
        float depth;

        Part(float x, float y, float z, int w, int h, int d, int u, int v) {
            this.x = x; this.y = y; this.z = z;
            this.w = w; this.h = h; this.d = d;
            this.u = u; this.v = v;
        }

        Part overlay(int u, int v, float inflate) {
            overlayU = u; overlayV = v; this.inflate = inflate;
            return this;
        }
    }

    private final Paint mPaint = new Paint();
    private final Matrix mMatrix = new Matrix();
    private Bitmap mSkin;
    private Bitmap mCape;
    private boolean mSlim;
    private float mYaw = 25;
    private float mPitch = 10;
    private float mLastX, mLastY;

    public SkinModelView(Context context) {
        super(context);
        mPaint.setFilterBitmap(false);
    }

    public void setSkin(Bitmap skin, boolean slim) {
        mSkin = skin;
        mSlim = slim;
        invalidate();
    }

    public void setCape(Bitmap cape) {
        mCape = cape;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if(event.getAction() == MotionEvent.ACTION_DOWN) {
            // Keeps the surrounding list from scrolling while rotating
            getParent().requestDisallowInterceptTouchEvent(true);
        } else if(event.getAction() == MotionEvent.ACTION_MOVE) {
            mYaw += (event.getX() - mLastX) * 0.6f;
            mPitch = Math.max(-40, Math.min(40, mPitch + (event.getY() - mLastY) * 0.3f));
            invalidate();
        }
        mLastX = event.getX();
        mLastY = event.getY();
        return true;
    }

    private List<Part> parts() {
        // Old 64x32 skins have no left limbs and only the hat as a second layer
        boolean modern = mSkin.getHeight() >= mSkin.getWidth();
        int arm = mSlim ? 3 : 4;
        float armX = 4 + arm / 2f;
        List<Part> parts = new ArrayList<>();
        parts.add(new Part(0, 12, 0, 8, 8, 8, 0, 0).overlay(32, 0, 0.5f));
        Part body = new Part(0, 2, 0, 8, 12, 4, 16, 16);
        Part rightArm = new Part(-armX, 2, 0, arm, 12, 4, 40, 16);
        Part leftArm = new Part(armX, 2, 0, arm, 12, 4, modern ? 32 : 40, modern ? 48 : 16);
        Part rightLeg = new Part(-2, -10, 0, 4, 12, 4, 0, 16);
        Part leftLeg = new Part(2, -10, 0, 4, 12, 4, modern ? 16 : 0, modern ? 48 : 16);
        if(modern) {
            body.overlay(16, 32, 0.25f);
            rightArm.overlay(40, 32, 0.25f);
            leftArm.overlay(48, 48, 0.25f);
            rightLeg.overlay(0, 32, 0.25f);
            leftLeg.overlay(0, 48, 0.25f);
        }
        Collections.addAll(parts, body, rightArm, leftArm, rightLeg, leftLeg);
        if(mCape != null) {
            Part cape = new Part(0, 0, -2.8f, 10, 16, 1, 0, 0);
            cape.cape = true;
            parts.add(cape);
        }
        return parts;
    }

    private float[] rotate(float x, float y, float z) {
        double yaw = Math.toRadians(mYaw), pitch = Math.toRadians(mPitch);
        float rx = (float) (x * Math.cos(yaw) + z * Math.sin(yaw));
        float rz = (float) (-x * Math.sin(yaw) + z * Math.cos(yaw));
        float ry = (float) (y * Math.cos(pitch) - rz * Math.sin(pitch));
        float depth = (float) (y * Math.sin(pitch) + rz * Math.cos(pitch));
        return new float[]{rx, ry, depth};
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if(mSkin == null) return;
        float scale = Math.min(getWidth() / 24f, getHeight() / 38f);
        List<Part> parts = parts();
        for(Part part : parts) part.depth = rotate(part.x, part.y, part.z)[2];
        Collections.sort(parts, (a, b) -> Float.compare(a.depth, b.depth));
        for(Part part : parts) {
            if(part.cape) {
                drawBox(canvas, part, mCape, 0, 0, 0, true, scale);
                continue;
            }
            // Far side of the second layer, then the body, then the near side of the layer
            if(part.overlayU >= 0) drawBox(canvas, part, mSkin, part.overlayU, part.overlayV, part.inflate, false, scale);
            drawBox(canvas, part, mSkin, part.u, part.v, 0, true, scale);
            if(part.overlayU >= 0) drawBox(canvas, part, mSkin, part.overlayU, part.overlayV, part.inflate, true, scale);
        }
    }

    private void drawBox(Canvas canvas, Part part, Bitmap texture, int u, int v, float inflate,
                         boolean near, float scale) {
        int w = (int) part.w, h = (int) part.h, d = (int) part.d;
        // Texture position of front, back, right, left, top and bottom
        int[][] uv = {
                {u + d, v + d, w, h}, {u + d + w + d, v + d, w, h},
                {u, v + d, d, h}, {u + d + w, v + d, d, h},
                {u + d, v, w, d}, {u + d + w, v, w, d}
        };
        if(part.cape) {
            // The design of a cape faces away from the player
            int[] swap = uv[0];
            uv[0] = uv[1];
            uv[1] = swap;
        }
        float ratio = texture.getWidth() / 64f;
        for(int face = 0; face < 6; face++) {
            boolean facing = rotate(NORMALS[face][0], NORMALS[face][1], NORMALS[face][2])[2] > 0.001f;
            if(facing != near) continue;
            float[] points = new float[6];
            for(int i = 0; i < 3; i++) {
                float[] p = rotate(part.x + CORNERS[face][i * 3] * (part.w / 2 + inflate),
                        part.y + CORNERS[face][i * 3 + 1] * (part.h / 2 + inflate),
                        part.z + CORNERS[face][i * 3 + 2] * (part.d / 2 + inflate));
                points[i * 2] = getWidth() / 2f + p[0] * scale;
                points[i * 2 + 1] = getHeight() / 2f - p[1] * scale;
            }
            int[] t = uv[face];
            mMatrix.setPolyToPoly(new float[]{0, 0, t[2], 0, 0, t[3]}, 0, points, 0, 3);
            Rect source = new Rect((int) (t[0] * ratio), (int) (t[1] * ratio),
                    (int) ((t[0] + t[2]) * ratio), (int) ((t[1] + t[3]) * ratio));
            canvas.save();
            canvas.concat(mMatrix);
            canvas.drawBitmap(texture, source, new RectF(0, 0, t[2], t[3]), mPaint);
            canvas.restore();
        }
    }
}
