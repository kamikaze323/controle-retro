package com.controleretro.gamepad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Controle remoto da TV box (em pé): direcional redondo com OK, Voltar, Início,
 * Menu do jogo, Select, Start (▶❚❚), volume e mudo. Os toques viram bits do relatório HID.
 */
public class RemotoView extends View {

    /** Bit de cada botão no relatório HID. A TV box traduz os extras (C, Z, THUMBL, THUMBR). */
    public static final int OK = PadView.A, VOLTAR = PadView.B, VOL_MAIS = 2, VOL_MENOS = 5,
            SELECT = PadView.SELECT, START = PadView.START, MENU = PadView.MENU, INICIO = 13, MUDO = 14;
    /** Só no celular: abre a caixa de texto (não vai para a box). */
    public static final int TECLADO = 15;

    private static final int FUNDO = 0xFF101216, CORPO = 0xFF1C2028, TECLA = 0xFF2B303A,
            TECLA_ACESA = 0xFF4A5262, TEXTO = 0xFFE9ECF2, APAGADO = 0xFF8A93A8, VERDE = 0xFF0F7B6C, ROXO = 0xFF6E56CF;

    static class Botao {
        String icone, rotulo;
        int bit, cor;
        boolean redondo;
        float x, y, r;
        RectF ret;

        boolean contem(float px, float py) {
            if (redondo) return Math.hypot(px - x, py - y) <= r * 1.25f;
            float m = ret.height() * 0.25f;
            return px >= ret.left - m && px <= ret.right + m && py >= ret.top - m && py <= ret.bottom + m;
        }
    }

    PadView.Ouvinte ouvinte;
    Runnable aoTeclado;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Botao> botoes = new ArrayList<>();
    private final RectF corpo = new RectF();
    private float dx, dy, dr, okr;
    private int estadoBotoes = 0, estadoHat = PadView.HAT_SOLTO;

    /** Volume segurado: repete o toque enquanto o dedo estiver em cima. */
    private int repetindo = -1;
    private boolean pulso;
    private final Runnable repetir = new Runnable() {
        public void run() {
            if (repetindo < 0 || (estadoBotoes & (1 << repetindo)) == 0) return;
            pulso = !pulso;
            int b = pulso ? estadoBotoes & ~(1 << repetindo) : estadoBotoes;
            if (ouvinte != null) ouvinte.mudou(b, estadoHat);
            postDelayed(this, pulso ? 60 : 140);
        }
    };

    public RemotoView(Context c) {
        super(c);
        setBackgroundColor(FUNDO);
        setHapticFeedbackEnabled(true);
        p.setTextAlign(Paint.Align.CENTER);
    }

    private Botao redondo(String icone, String rotulo, int bit, int cor, float x, float y, float r) {
        Botao b = new Botao();
        b.icone = icone; b.rotulo = rotulo; b.bit = bit; b.cor = cor; b.redondo = true; b.x = x; b.y = y; b.r = r;
        botoes.add(b);
        return b;
    }

    private Botao pilula(String icone, int bit, int cor, float l, float t, float r, float bb) {
        Botao b = new Botao();
        b.icone = icone; b.bit = bit; b.cor = cor; b.ret = new RectF(l, t, r, bb);
        botoes.add(b);
        return b;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        botoes.clear();
        float lado = Math.min(w, h * 0.56f);          // largura útil do controle
        float l = (w - lado) / 2f;
        corpo.set(l + lado * 0.02f, h * 0.015f, l + lado * 0.98f, h * 0.985f);
        float cx = w / 2f, br = lado * 0.085f;

        // Linha de cima: Início e Menu do jogo
        float y1 = h * 0.09f;
        redondo("⌂", "Início", INICIO, TECLA, cx - lado * 0.27f, y1, br);
        redondo("☰", "Menu do jogo", MENU, ROXO, cx + lado * 0.27f, y1, br);
        redondo("⌨", "Teclado", TECLADO, TECLA, cx, y1, br * 0.85f);

        // Direcional redondo com OK no meio
        dx = cx; dy = h * 0.36f; dr = lado * 0.36f; okr = dr * 0.40f;

        // Voltar, Select e Start
        float y3 = h * 0.635f;
        redondo("↩", "Voltar", VOLTAR, TECLA, cx - lado * 0.27f, y3, br);
        float pw = lado * 0.17f, ph = br * 0.75f;
        pilula("SELECT", SELECT, TECLA, cx - pw / 2, y3 - ph / 2, cx + pw / 2, y3 + ph / 2);
        redondo("▶❚❚", "Start", START, TECLA, cx + lado * 0.27f, y3, br);

        // Volume e mudo
        float y4 = h * 0.83f, vh = br * 1.35f;
        Botao menos = pilula("−", VOL_MENOS, TECLA, cx - lado * 0.40f, y4 - vh / 2, cx - lado * 0.08f, y4 + vh / 2);
        Botao mais = pilula("+", VOL_MAIS, TECLA, cx - lado * 0.08f, y4 - vh / 2, cx + lado * 0.24f, y4 + vh / 2);
        menos.rotulo = "VOL"; mais.rotulo = "VOL";
        redondo("🔇", "Mudo", MUDO, TECLA, cx + lado * 0.33f, y4, br * 0.85f);
    }

    private boolean apertado(int bit) {
        return (estadoBotoes & (1 << bit)) != 0;
    }

    private static int clarear(int cor) {
        int r = Math.min(255, ((cor >> 16) & 0xFF) + 60);
        int g = Math.min(255, ((cor >> 8) & 0xFF) + 60);
        int b = Math.min(255, (cor & 0xFF) + 60);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private void seta(Canvas c, float x, float y, float t, int dir) {
        Path s = new Path();
        // dir: 0 cima, 2 direita, 4 baixo, 6 esquerda
        double a = Math.toRadians(dir * 45);
        float sx = (float) Math.sin(a), sy = (float) -Math.cos(a);
        float px = -sy, py = sx;
        s.moveTo(x + sx * t, y + sy * t);
        s.lineTo(x - sx * t * 0.5f + px * t, y - sy * t * 0.5f + py * t);
        s.lineTo(x - sx * t * 0.5f - px * t, y - sy * t * 0.5f - py * t);
        s.close();
        c.drawPath(s, p);
    }

    @Override
    protected void onDraw(Canvas c) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(CORPO);
        float rc = corpo.width() * 0.16f;
        c.drawRoundRect(corpo, rc, rc, p);

        // Anel do direcional
        p.setColor(TECLA);
        c.drawCircle(dx, dy, dr, p);
        int h = estadoHat;
        if (h != PadView.HAT_SOLTO) {
            p.setColor(TECLA_ACESA);
            RectF arco = new RectF(dx - dr, dy - dr, dx + dr, dy + dr);
            c.drawArc(arco, h * 45 - 90 - 45, 90, true, p);
        }
        // divisórias
        p.setColor(CORPO);
        p.setStrokeWidth(dr * 0.025f);
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(45 + i * 90);
            c.drawLine(dx + (float) Math.cos(a) * okr, dy + (float) Math.sin(a) * okr,
                    dx + (float) Math.cos(a) * dr, dy + (float) Math.sin(a) * dr, p);
        }
        p.setColor(APAGADO);
        float meio = (dr + okr) / 2f, t = dr * 0.09f;
        seta(c, dx, dy - meio, t, 0);
        seta(c, dx + meio, dy, t, 2);
        seta(c, dx, dy + meio, t, 4);
        seta(c, dx - meio, dy, t, 6);
        // OK
        p.setColor(CORPO);
        c.drawCircle(dx, dy, okr * 1.08f, p);
        p.setColor(apertado(OK) ? clarear(VERDE) : VERDE);
        c.drawCircle(dx, dy, apertado(OK) ? okr * 0.95f : okr, p);
        p.setColor(TEXTO);
        p.setFakeBoldText(true);
        p.setTextSize(okr * 0.55f);
        c.drawText("OK", dx, dy + okr * 0.2f, p);

        for (Botao b : botoes) {
            boolean on = apertado(b.bit);
            p.setColor(on ? clarear(b.cor) : b.cor);
            if (b.redondo) {
                c.drawCircle(b.x, b.y, on ? b.r * 0.94f : b.r, p);
                p.setColor(TEXTO);
                p.setFakeBoldText(false);
                p.setTextSize(b.icone.length() > 2 ? b.r * 0.5f : b.r * 0.9f);
                c.drawText(b.icone, b.x, b.y + p.getTextSize() * 0.35f, p);
                p.setColor(APAGADO);
                p.setTextSize(b.r * 0.36f);
                c.drawText(b.rotulo, b.x, b.y + b.r * 1.55f, p);
            } else {
                float rr = b.ret.height() / 2;
                RectF r = new RectF(b.ret);
                if (b.bit == VOL_MENOS) r.right += rr;      // as duas metades formam uma pílula só
                if (b.bit == VOL_MAIS) r.left -= rr;
                if (b.bit == VOL_MENOS || b.bit == VOL_MAIS) {
                    c.save();
                    c.clipRect(b.ret);
                    c.drawRoundRect(r, rr, rr, p);
                    c.restore();
                } else {
                    c.drawRoundRect(r, rr, rr, p);
                }
                p.setColor(TEXTO);
                p.setFakeBoldText(b.bit == SELECT);
                p.setTextSize(b.bit == SELECT ? b.ret.height() * 0.36f : b.ret.height() * 0.55f);
                c.drawText(b.icone, b.ret.centerX(), b.ret.centerY() + p.getTextSize() * 0.35f, p);
            }
        }
        // rótulo e divisória do volume
        Botao menos = null;
        for (Botao b : botoes) if (b.bit == VOL_MENOS) menos = b;
        if (menos != null) {
            p.setColor(CORPO);
            p.setStrokeWidth(menos.ret.height() * 0.04f);
            float xs = menos.ret.right, ym = menos.ret.height() * 0.22f;
            c.drawLine(xs, menos.ret.top + ym, xs, menos.ret.bottom - ym, p);
            p.setColor(APAGADO);
            p.setFakeBoldText(false);
            p.setTextSize(menos.ret.height() * 0.27f);
            c.drawText("Volume", xs, menos.ret.bottom + menos.ret.height() * 0.45f, p);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int acao = e.getActionMasked();
        int bts = 0, hat = PadView.HAT_SOLTO;
        if (acao != MotionEvent.ACTION_UP && acao != MotionEvent.ACTION_CANCEL) {
            for (int i = 0; i < e.getPointerCount(); i++) {
                if (acao == MotionEvent.ACTION_POINTER_UP && i == e.getActionIndex()) continue;
                float x = e.getX(i), y = e.getY(i);
                float ax = x - dx, ay = y - dy;
                double d = Math.hypot(ax, ay);
                if (d <= okr) {
                    bts |= 1 << OK;
                    continue;
                }
                if (d <= dr * 1.08) {
                    double graus = Math.toDegrees(Math.atan2(ax, -ay));
                    if (graus < 0) graus += 360;
                    hat = (((int) Math.floor((graus + 45) / 90)) % 4) * 2;   // só 4 direções
                    continue;
                }
                for (Botao b : botoes) if (b.contem(x, y)) bts |= 1 << b.bit;
            }
        }
        if (bts != estadoBotoes || hat != estadoHat) {
            int novos = bts & ~estadoBotoes;
            boolean novo = novos != 0 || (hat != PadView.HAT_SOLTO && hat != estadoHat);
            estadoBotoes = bts;
            estadoHat = hat;
            if (novo) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            if ((novos & (1 << TECLADO)) != 0 && aoTeclado != null) post(aoTeclado);
            if (ouvinte != null) ouvinte.mudou(bts & ~(1 << TECLADO), hat);
            removeCallbacks(repetir);
            repetindo = (novos & (1 << VOL_MAIS)) != 0 ? VOL_MAIS : (novos & (1 << VOL_MENOS)) != 0 ? VOL_MENOS : -1;
            if (repetindo >= 0) { pulso = false; postDelayed(repetir, 450); }
            invalidate();
        }
        return true;
    }
}
