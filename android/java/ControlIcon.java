package app.spicetify.extension.spotify.extensions;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

final class ControlIcon extends Drawable {
    static final int HEART = 0;
    static final int STAR = 1;
    static final int CHECKBOX = 2;
    static final int CHECKED = 3;
    static final int MUSIC = 4;
    static final int SEARCH = 5;
    static final int CLOSE = 6;

    private final int glyph;
    private final int size;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();

    ControlIcon(int glyph, int size, int color, boolean selected) {
        this.glyph = glyph;
        this.size = size;
        paint.setColor(color);
        paint.setStrokeWidth(1.85f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(selected && (glyph == HEART || glyph == STAR) ? Paint.Style.FILL : Paint.Style.STROKE);
        if (glyph == HEART) {
            outline.moveTo(12, 21);
            outline.cubicTo(7.5f, 17.5f, 2, 13.5f, 2, 8.5f);
            outline.cubicTo(2, 3, 8.7f, 1.5f, 12, 6);
            outline.cubicTo(15.3f, 1.5f, 22, 3, 22, 8.5f);
            outline.cubicTo(22, 13.5f, 16.5f, 17.5f, 12, 21);
            outline.close();
        } else if (glyph == STAR) {
            for (int point = 0; point < 10; point++) {
                double angle = Math.PI * (point / 5.0 - 0.5);
                float radius = point % 2 == 0 ? 10.5f : 4.7f;
                float x = 12 + radius * (float) Math.cos(angle);
                float y = 12 + radius * (float) Math.sin(angle);
                if (point == 0) outline.moveTo(x, y);
                else outline.lineTo(x, y);
            }
            outline.close();
        }
    }

    @Override public void draw(Canvas canvas) {
        canvas.save();
        canvas.translate(getBounds().left, getBounds().top);
        canvas.scale(getBounds().width() / 24f, getBounds().height() / 24f);
        switch (glyph) {
            case HEART:
            case STAR:
                canvas.drawPath(outline, paint);
                break;
            case CHECKBOX:
            case CHECKED:
                canvas.drawRoundRect(2.5f, 2.5f, 21.5f, 21.5f, 3, 3, paint);
                if (glyph == CHECKED) {
                    canvas.drawLine(7, 12, 10.5f, 15.5f, paint);
                    canvas.drawLine(10.5f, 15.5f, 17, 9, paint);
                }
                break;
            case MUSIC:
                canvas.drawOval(5, 14, 11, 19, paint);
                canvas.drawLine(11, 16, 11, 5, paint);
                canvas.drawLine(11, 5, 18, 7, paint);
                break;
            case SEARCH:
                canvas.drawCircle(10, 10, 6, paint);
                canvas.drawLine(14.5f, 14.5f, 20, 20, paint);
                break;
            case CLOSE:
                canvas.drawLine(6, 6, 18, 18, paint);
                canvas.drawLine(18, 6, 6, 18, paint);
                break;
        }
        canvas.restore();
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
}
