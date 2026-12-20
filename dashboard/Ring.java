package local.dashboard;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/** A donut gauge, modelled on the SCR01 home screen: a track, a progress arc from the top, and centre text. */
public class Ring extends View {
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final float dp = getResources().getDisplayMetrics().density;
    private float fraction;
    private final ValueAnimator sweep = new ValueAnimator();
    private String bigText = "", smallText = "";
    private int color = getContext().getColor(R.color.accent);

    public Ring(Context c, AttributeSet a) {
        super(c, a);
        sweep.setDuration(280);
        sweep.addUpdateListener(animation -> {
            fraction = (float) animation.getAnimatedValue();
            invalidate();
        });
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        big.setColor(c.getColor(R.color.text));
        big.setTextAlign(Paint.Align.CENTER);
        small.setColor(c.getColor(R.color.text_dim));
        small.setTextAlign(Paint.Align.CENTER);
    }

    void set(float fraction, String bigText, String smallText, int color) {
        float target = Math.max(0, Math.min(1, fraction));
        sweep.cancel();
        // Skip tiny changes on periodic refreshes and updates behind the app list.
        if (isShown() && getWindowVisibility() == VISIBLE && Math.abs(target - this.fraction) >= 0.01f) {
            sweep.setFloatValues(this.fraction, target);
            sweep.start();
        } else {
            this.fraction = target;
        }
        this.bigText = bigText == null ? "" : bigText;
        this.smallText = smallText == null ? "" : smallText;
        this.color = color;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        sweep.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float size = Math.min(w, h) * 0.92f; // Inset the gauge without shrinking the touch target.
        float stroke = size * 0.085f;
        arc.setStrokeWidth(stroke);
        float pad = stroke / 2 + dp;
        box.set((w - size) / 2 + pad, (h - size) / 2 + pad, (w + size) / 2 - pad, (h + size) / 2 - pad);
        arc.setColor(getContext().getColor(R.color.grid));
        c.drawArc(box, 0, 360, false, arc);
        if (fraction > 0) {
            arc.setColor(color);
            c.drawArc(box, -90, 360 * fraction, false, arc);
        }
        float cx = w / 2, cy = h / 2;
        big.setTextSize(size * (smallText.isEmpty() ? 0.26f : 0.19f));
        float width = big.measureText(bigText);
        if (width > size * 0.70f) big.setTextSize(big.getTextSize() * size * 0.70f / width);
        if (smallText.isEmpty()) {
            c.drawText(bigText, cx, cy - (big.ascent() + big.descent()) / 2, big);
        } else {
            c.drawText(bigText, cx, cy, big);
            small.setTextSize(size * 0.12f);
            c.drawText(smallText, cx, cy + size * 0.17f, small);
        }
    }
}
