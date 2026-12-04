package research.spatial.polaroid;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

final class PaperSweep extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final long started=SystemClock.elapsedRealtime();

    PaperSweep(Context context) { super(context); }

    @Override protected void onDraw(Canvas canvas) {
        float t=((SystemClock.elapsedRealtime()-started)%1250)/1250f;
        float height=getHeight(), x=getWidth()*((t*1.62f)-.31f);
        float band=Math.max(1,getWidth()*.26f);
        paint.setShader(new LinearGradient(x-band,0,x+band,height*.18f,
            new int[]{0x0016c6ff,0x7a61dfff,0xc7ffffff,0x80f589eb,0x00f589eb},null,Shader.TileMode.CLAMP));
        canvas.drawRect(0,0,getWidth(),getHeight(),paint);
        postInvalidateOnAnimation();
    }
}
