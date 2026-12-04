package research.spatial.polaroid;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class PolaroidDesign {
    static final int SHELL = 0xffefe8da;
    static final int PAPER = 0xfffffcf2;
    static final int INK = 0xff1f1d1a;
    static final int MUTED = 0xff6b6358;
    static final int LINE = 0xffd9cfbd;
    static final int SHUTTER = 0xffad301f;
    static final int ERROR = 0xffa8321f;
    static final int ERROR_SURFACE = 0xfff6e3dc;
    static final int SUCCESS = 0xff3d6b46;

    enum Icon { ALBUM, FLIP, WALL, DOWNLOAD, CHECK }
    private final Activity activity;

    PolaroidDesign(Activity activity) { this.activity = activity; }

    int dp(int size) { return Math.round(size * activity.getResources().getDisplayMetrics().density); }

    TextView text(String label, float size, int color) {
        TextView view = new TextView(activity);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    TextView title(String label, float size) {
        TextView view = text(label, size, INK);
        view.setTypeface(Typeface.create("serif", Typeface.BOLD));
        view.setAccessibilityHeading(true);
        return view;
    }

    GradientDrawable shape(int fill, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    Drawable ripple(int fill, int radius, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(0x241f1d1a),
            shape(fill, radius, stroke), shape(0xffffffff, radius, 0));
    }

    Button pill(String title, boolean primary, Runnable action) {
        Button view = new Button(activity);
        view.setAllCaps(false);
        view.setText(title);
        view.setTextSize(16);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setTextColor(primary ? PAPER : INK);
        view.setMinHeight(dp(48));
        view.setMinimumHeight(dp(48));
        view.setMinWidth(0);
        view.setPadding(dp(14), dp(8), dp(14), dp(8));
        view.setStateListAnimator(null);
        view.setBackground(ripple(primary ? SHUTTER : PAPER, 40, primary ? 0 : LINE));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    LinearLayout card(LinearLayout parent, String name) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(13), dp(15), dp(15));
        card.setBackground(shape(PAPER, 14, LINE));
        LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, -2);
        position.bottomMargin = dp(12);
        parent.addView(card, position);
        TextView heading = title(name, 17);
        heading.setPadding(0, 0, 0, dp(6));
        card.addView(heading);
        return card;
    }

    TextView iconButton(String label, Icon icon, boolean circle, Runnable action) {
        TextView view = text(circle ? "" : label, 12, INK);
        view.setGravity(android.view.Gravity.CENTER);
        view.setContentDescription(label);
        view.setMinHeight(dp(circle ? 48 : 64));
        view.setMinWidth(dp(circle ? 48 : 64));
        view.setPadding(dp(5), dp(circle ? 11 : 9), dp(5), dp(5));
        if (circle) view.setBackground(ripple(PAPER, 32, LINE));
        else view.setBackground(ripple(0x00ffffff, 14, 0));
        Drawable artwork = icon(icon, INK);
        view.setCompoundDrawables(null, artwork, null, null);
        view.setCompoundDrawablePadding(dp(4));
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        view.setOnClickListener(v -> action.run());
        return view;
    }

    Drawable icon(Icon icon, int color) {
        Drawable image = new Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(Canvas canvas) {
                canvas.save();
                canvas.translate(getBounds().left, getBounds().top);
                canvas.scale(getBounds().width()/24f, getBounds().height()/24f);
                paint.setColor(color);
                paint.setStrokeWidth(1.7f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStyle(Paint.Style.STROKE);
                Path line = new Path();
                switch (icon) {
                    case ALBUM -> {
                        canvas.drawRoundRect(3,6,18,20,2,2,paint);
                        canvas.drawArc(7,3,22,17,180,180,false,paint);
                        canvas.drawCircle(13,10,1,paint);
                        line.moveTo(4,17); line.lineTo(8,13); line.lineTo(12,17); line.lineTo(15,14); line.lineTo(18,17);
                    }
                    case FLIP -> {
                        canvas.drawRoundRect(3,6,21,19,3,3,paint);
                        canvas.drawArc(8,8,16,17,180,180,false,paint);
                        canvas.drawArc(8,8,16,17,0,180,false,paint);
                        line.moveTo(6.5f,11); line.lineTo(8,12.5f); line.lineTo(9.5f,11);
                        line.moveTo(14.5f,14); line.lineTo(16,12.5f); line.lineTo(17.5f,14);
                    }
                    case WALL -> {
                        for (int y = 4; y <= 14; y += 10)
                            for (int x = 4; x <= 14; x += 10) canvas.drawRoundRect(x,y,x+6,y+6,1,1,paint);
                    }
                    case DOWNLOAD -> {
                        line.moveTo(12,4); line.lineTo(12,18);
                        line.moveTo(6,12); line.lineTo(12,18); line.lineTo(18,12);
                    }
                    case CHECK -> {
                        line.moveTo(5,12); line.lineTo(10,17); line.lineTo(19,7);
                    }
                }
                canvas.drawPath(line,paint);
                canvas.restore();
            }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
        image.setBounds(0, 0, dp(24), dp(24));
        return image;
    }
}
