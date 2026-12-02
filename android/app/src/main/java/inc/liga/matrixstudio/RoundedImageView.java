package inc.liga.matrixstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

public class RoundedImageView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final Rect destination = new Rect();
    private final RectF bounds = new RectF();
    private Bitmap bitmap;
    private float radius = 14f;
    private boolean centerCrop = true;

    public RoundedImageView(Context context) {
        super(context);
        paint.setFilterBitmap(true);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public RoundedImageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setFilterBitmap(true);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setBitmap(Bitmap value, float cornerRadius, boolean crop) {
        if (bitmap != null && bitmap != value && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
        bitmap = value;
        radius = cornerRadius;
        centerCrop = crop;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null || bitmap.isRecycled() || getWidth() == 0 || getHeight() == 0) {
            return;
        }

        bounds.set(0, 0, getWidth(), getHeight());
        clipPath.reset();
        clipPath.addRoundRect(bounds, radius, radius, Path.Direction.CCW);
        int save = canvas.save();
        canvas.clipPath(clipPath);

        int sourceWidth = bitmap.getWidth();
        int sourceHeight = bitmap.getHeight();
        float scale;
        if (centerCrop) {
            scale = Math.max(getWidth() / (float) sourceWidth, getHeight() / (float) sourceHeight);
        } else {
            scale = Math.min(getWidth() / (float) sourceWidth, getHeight() / (float) sourceHeight);
        }
        int scaledWidth = Math.round(sourceWidth * scale);
        int scaledHeight = Math.round(sourceHeight * scale);
        destination.set((getWidth() - scaledWidth) / 2, (getHeight() - scaledHeight) / 2,
                (getWidth() + scaledWidth) / 2, (getHeight() + scaledHeight) / 2);
        canvas.drawBitmap(bitmap, null, destination, paint);
        canvas.restoreToCount(save);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
        bitmap = null;
        super.onDetachedFromWindow();
    }
}
