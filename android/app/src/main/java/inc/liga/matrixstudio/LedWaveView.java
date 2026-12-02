package inc.liga.matrixstudio;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;

public class LedWaveView extends View {
    private static final int COLUMNS = 56;
    private static final int ROWS = 29;
    private static final int CYAN = Color.rgb(97, 228, 245);
    private static final int VIOLET = Color.rgb(151, 145, 238);
    private static final int PINK = Color.rgb(242, 120, 171);
    private static final int BORDER = Color.rgb(39, 44, 53);
    private static final int PRIMARY = Color.rgb(97, 228, 245);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scanPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator animator;
    private float scanProgress;
    private boolean searching;

    public LedWaveView(Context context) {
        super(context);
        init();
    }

    public LedWaveView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        paint.setStyle(Paint.Style.FILL);
        scanPaint.setStyle(Paint.Style.FILL);
    }

    public void setSearching(boolean value) {
        if (searching == value) {
            return;
        }
        searching = value;
        if (searching && animationEnabled()) {
            startAnimation();
        } else {
            stopAnimation();
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int desiredHeight = Math.round(width / 1.9f);
        setMeasuredDimension(width, resolveSize(desiredHeight, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }

        float dx = width / (float) (COLUMNS + 1);
        float dy = height / (float) (ROWS + 1);
        for (int x = 0; x < COLUMNS; x++) {
            float t = x / (float) (COLUMNS - 1);
            double wave = 13 + Math.sin(t * Math.PI * 2.05 - 1.05) * 6;
            double secondWave = 14.5 + Math.sin(t * Math.PI * 2.05 - 0.6) * 6;
            int color = t < 0.54f ? CYAN : t < 0.75f ? VIOLET : PINK;
            float edge = (float) Math.min(1, Math.min(t * 7, (1 - t) * 7));

            for (int y = 0; y < ROWS; y++) {
                double distance = Math.min(Math.abs(y - wave), Math.abs(y - secondWave));
                double glow = Math.exp(-distance * distance / 2.7) * edge;
                double halo = Math.exp(-distance * distance / 17) * 0.12 * edge;
                double opacity = Math.min(0.98, glow + halo);
                if (glow > 0.2) {
                    paint.setShadowLayer(6, 0, 0, withAlpha(color, (float) (glow * 0.65)));
                } else {
                    paint.clearShadowLayer();
                }
                paint.setColor(opacity > 0.035 ? withAlpha(color, (float) opacity) : withAlpha(BORDER, 0.4f));
                float radius = Math.max(0.9f, dx * (glow > 0.5f ? 0.23f : 0.18f));
                canvas.drawCircle((x + 1) * dx, (y + 1) * dy, radius, paint);
            }
        }

        if (searching && animationEnabled()) {
            float scanX = scanProgress * width;
            scanPaint.setColor(withAlpha(PRIMARY, 0.08f));
            canvas.drawRect(scanX, 0, scanX + width * 0.1f, height, scanPaint);
            scanPaint.setColor(withAlpha(PRIMARY, 0.45f));
            canvas.drawRect(scanX, 0, scanX + 1, height, scanPaint);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimation();
        super.onDetachedFromWindow();
    }

    private void startAnimation() {
        if (animator != null) {
            return;
        }
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(1800);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.addUpdateListener(animation -> {
            scanProgress = (float) animation.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stopAnimation() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    private boolean animationEnabled() {
        return Settings.Global.getFloat(getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
    }

    private static int withAlpha(int color, float alpha) {
        int value = Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f);
        return Color.argb(value, Color.red(color), Color.green(color), Color.blue(color));
    }
}
