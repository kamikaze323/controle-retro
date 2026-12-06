package com.controleretro.gamepad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Desenha o controle e transforma os toques (vários dedos) em botões + direcional. */
public class PadView extends View {

    public interface Ouvinte {
        void mudou(int botoes, int hat);
    }

    /** Bit de cada botão no relatório HID (botão HID = bit + 1). */
    public static final int A = 0, B = 1, X = 3, Y = 4, L = 6, R = 7, L2 = 8, R2 = 9,
            SELECT = 10, START = 11, MENU = 12;
    public static final int HAT_SOLTO = 8;

    static class Botao {
        String rotulo;
        int bit, cor;
        boolean redondo;
        float x, y, r;
        RectF ret;

        boolean contem(float px, float py) {
            if (redondo) return Math.hypot(px - x, py - y) <= r * 1.3f;
            float mx = ret.width() * 0.15f, my = ret.height() * 0.25f;
            return px >= ret.left - mx && px <= ret.right + mx && py >= ret.top - my && py <= ret.bottom + my;
        }
    }

    Ouvinte ouvinte;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Botao> botoes = new ArrayList<>();
    private float dx, dy, dr;
    private int estadoBotoes = 0, estadoHat = HAT_SOLTO;

    public PadView(Context c) {
        super(c);
        setBackgroundColor(0xFF15171C);
        setHapticFeedbackEnabled(true);
        p.setTextAlign(Paint.Align.CENTER);
        p.setFakeBoldText(true);
    }

    private Botao circulo(String rot, int bit, int cor, float x, float y, float r) {
        Botao b = new Botao();
        b.rotulo = rot; b.bit = bit; b.cor = cor; b.redondo = true; b.x = x; b.y = y; b.r = r;
        return b;
    }

    private Botao retangulo(String rot, int bit, int cor, float l, float t, float rr, float bb) {
        Botao b = new Botao();
        b.rotulo = rot; b.bit = bit; b.cor = cor; b.ret = new RectF(l, t, rr, bb);
        return b;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        botoes.clear();
        float r = Math.min(w * 0.15f, h * 0.30f);
        dx = w * 0.18f; dy = h * 0.60f; dr = r;

        float cx = w * 0.82f, cy = h * 0.60f, s = r * 0.68f, br = r * 0.36f;
        botoes.add(circulo("X", X, 0xFF3E7BFA, cx, cy - s, br));
        botoes.add(circulo("A", A, 0xFFE5484D, cx + s, cy, br));
        botoes.add(circulo("B", B, 0xFFF5C518, cx, cy + s, br));
        botoes.add(circulo("Y", Y, 0xFF30A46C, cx - s, cy, br));

        float top = h * 0.04f, th = h * 0.13f;
        botoes.add(retangulo("L", L, 0xFF5B6170, w * 0.03f, top, w * 0.22f, top + th));
        botoes.add(retangulo("L2", L2, 0xFF3F4450, w * 0.24f, top, w * 0.35f, top + th));
        botoes.add(retangulo("R2", R2, 0xFF3F4450, w * 0.65f, top, w * 0.76f, top + th));
        botoes.add(retangulo("R", R, 0xFF5B6170, w * 0.78f, top, w * 0.97f, top + th));

        float py = h * 0.86f, ph = h * 0.09f, pw = w * 0.10f;
        botoes.add(retangulo("SELECT", SELECT, 0xFF3F4450, w * 0.37f - pw / 2, py, w * 0.37f + pw / 2, py + ph));
        botoes.add(retangulo("MENU", MENU, 0xFF6E56CF, w * 0.50f - pw / 2, py, w * 0.50f + pw / 2, py + ph));
        botoes.add(retangulo("START", START, 0xFF3F4450, w * 0.63f - pw / 2, py, w * 0.63f + pw / 2, py + ph));
    }

    private boolean apertado(int bit) {
        return (estadoBotoes & (1 << bit)) != 0;
    }

    private static int clarear(int cor) {
        int r = Math.min(255, ((cor >> 16) & 0xFF) + 70);
        int g = Math.min(255, ((cor >> 8) & 0xFF) + 70);
        int b = Math.min(255, (cor & 0xFF) + 70);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    @Override
    protected void onDraw(Canvas c) {
        // Direcional em cruz
        float bw = dr * 0.33f, raio = dr * 0.12f;
        int base = 0xFF3F4450, aceso = 0xFF8A93A8;
        p.setColor(base);
        c.drawRoundRect(new RectF(dx - bw, dy - dr, dx + bw, dy + dr), raio, raio, p);
        c.drawRoundRect(new RectF(dx - dr, dy - bw, dx + dr, dy + bw), raio, raio, p);
        int h = estadoHat;
        p.setColor(aceso);
        if (h == 7 || h == 0 || h == 1) c.drawRoundRect(new RectF(dx - bw, dy - dr, dx + bw, dy - bw), raio, raio, p);
        if (h == 1 || h == 2 || h == 3) c.drawRoundRect(new RectF(dx + bw, dy - bw, dx + dr, dy + bw), raio, raio, p);
        if (h == 3 || h == 4 || h == 5) c.drawRoundRect(new RectF(dx - bw, dy + bw, dx + bw, dy + dr), raio, raio, p);
        if (h == 5 || h == 6 || h == 7) c.drawRoundRect(new RectF(dx - dr, dy - bw, dx - bw, dy + bw), raio, raio, p);
        p.setColor(0xFF2A2E37);
        c.drawCircle(dx, dy, bw * 0.55f, p);

        for (Botao b : botoes) {
            boolean on = apertado(b.bit);
            p.setColor(on ? clarear(b.cor) : b.cor);
            if (b.redondo) {
                c.drawCircle(b.x, b.y, on ? b.r * 0.94f : b.r, p);
                p.setColor(0xFFFFFFFF);
                p.setTextSize(b.r * 0.8f);
                c.drawText(b.rotulo, b.x, b.y + b.r * 0.28f, p);
            } else {
                float rr = b.ret.height() / 2;
                c.drawRoundRect(b.ret, rr, rr, p);
                p.setColor(0xFFFFFFFF);
                p.setTextSize(Math.min(b.ret.height() * 0.42f, b.ret.width() * 0.2f));
                c.drawText(b.rotulo, b.ret.centerX(), b.ret.centerY() + p.getTextSize() * 0.35f, p);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int acao = e.getActionMasked();
        int bts = 0, hat = HAT_SOLTO;
        if (acao != MotionEvent.ACTION_UP && acao != MotionEvent.ACTION_CANCEL) {
            for (int i = 0; i < e.getPointerCount(); i++) {
                if (acao == MotionEvent.ACTION_POINTER_UP && i == e.getActionIndex()) continue;
                float x = e.getX(i), y = e.getY(i);
                float ax = x - dx, ay = y - dy;
                double d = Math.hypot(ax, ay);
                if (d <= dr * 1.35) {
                    if (d > dr * 0.18) {
                        double graus = Math.toDegrees(Math.atan2(ax, -ay));
                        if (graus < 0) graus += 360;
                        hat = ((int) Math.floor((graus + 22.5) / 45)) % 8;
                    }
                    continue;
                }
                for (Botao b : botoes) if (b.contem(x, y)) bts |= 1 << b.bit;
            }
        }
        if (bts != estadoBotoes || hat != estadoHat) {
            boolean novo = (bts & ~estadoBotoes) != 0 || (hat != HAT_SOLTO && hat != estadoHat);
            estadoBotoes = bts;
            estadoHat = hat;
            if (novo) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (ouvinte != null) ouvinte.mudou(bts, hat);
            invalidate();
        }
        return true;
    }
}
