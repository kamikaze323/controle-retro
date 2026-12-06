package com.controleretro.gamepad;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Mini janela por cima do jogo: continuar, salvar no slot, carregar slot, sair. */
public class MenuJogo extends Activity {
    private static final int CONTINUAR = 0, SALVAR = 1, CARREGAR = 2, SAIR = 3;
    private static final int SLOTS = 5;
    private static final int VERDE = 0xFF0F7B6C;
    private static final File PASTA_ESTADOS = new File("/storage/emulated/0/RetroArch/states");

    private String jogo;
    private int slot = 1, sel = CONTINUAR;
    private final TextView[] linhas = new TextView[4];
    private TextView info;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle salvo) {
        super.onCreate(salvo);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        prefs = getSharedPreferences("menu_jogo", MODE_PRIVATE);
        jogo = Retro.nomeDoJogo(getIntent().getStringExtra("status"));
        if (jogo != null) slot = prefs.getInt("slot_" + jogo, 1);
        montar();
        atualizar();
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private TextView texto(float sp, int cor, boolean negrito) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void montar() {
        FrameLayout fundo = new FrameLayout(this);
        fundo.setBackgroundColor(0x99000000);

        LinearLayout painel = new LinearLayout(this);
        painel.setOrientation(LinearLayout.VERTICAL);
        painel.setPadding(dp(28), dp(22), dp(28), dp(22));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xF01B1E24);
        g.setCornerRadius(dp(18));
        g.setStroke(dp(2), VERDE);
        painel.setBackground(g);

        TextView titulo = texto(24, Color.WHITE, true);
        titulo.setText("Jogo pausado");
        painel.addView(titulo);
        TextView nome = texto(14, 0xFFB8BFCC, false);
        nome.setText(jogo != null ? jogo : " ");
        nome.setSingleLine(true);
        nome.setPadding(0, dp(2), 0, dp(14));
        painel.addView(nome);

        if (!TeclaMenu.JOGADORES.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < TeclaMenu.JOGADORES.size(); i++) {
                if (i > 0) sb.append("\n");
                sb.append("Jogador ").append(i + 1).append(": ").append(TeclaMenu.JOGADORES.get(i));
            }
            TextView jogadores = texto(14, 0xFF7FD1C1, false);
            jogadores.setText(sb);
            jogadores.setPadding(0, dp(-8), 0, dp(12));
            painel.addView(jogadores);
        }

        for (int i = 0; i < linhas.length; i++) {
            TextView t = texto(19, Color.WHITE, false);
            t.setPadding(dp(16), dp(10), dp(16), dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(4);
            final int indice = i;
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    sel = indice;
                    confirmar();
                }
            });
            painel.addView(t, lp);
            linhas[i] = t;
        }

        info = texto(14, 0xFF7FD1C1, false);
        info.setPadding(dp(16), dp(14), dp(16), 0);
        painel.addView(info);

        TextView ajuda = texto(13, 0xFF8A93A8, false);
        ajuda.setText("↑↓ escolher   ←→ trocar slot   A confirmar   B voltar ao jogo");
        ajuda.setPadding(dp(16), dp(10), dp(16), 0);
        painel.addView(ajuda);

        fundo.addView(painel, new FrameLayout.LayoutParams(dp(500), -2, Gravity.CENTER));
        setContentView(fundo);
    }

    private File arquivoDoSlot(int n) {
        if (jogo == null) return null;
        String alvo = jogo + ".state" + (n == 0 ? "" : String.valueOf(n));
        File direto = new File(PASTA_ESTADOS, alvo);
        if (direto.isFile()) return direto;
        File[] pastas = PASTA_ESTADOS.listFiles();
        if (pastas != null) for (File p : pastas) {
            File f = new File(p, alvo);
            if (p.isDirectory() && f.isFile()) return f;
        }
        return null;
    }

    private void atualizar() {
        String[] rot = {"Continuar", "Salvar no slot   ‹ " + slot + " ›", "Carregar slot   ‹ " + slot + " ›", "Sair do jogo"};
        for (int i = 0; i < linhas.length; i++) {
            linhas[i].setText(rot[i]);
            boolean on = i == sel;
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(10));
            g.setColor(on ? VERDE : Color.TRANSPARENT);
            linhas[i].setBackground(g);
            linhas[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        if (sel == SALVAR || sel == CARREGAR) {
            File f = arquivoDoSlot(slot);
            if (f != null) {
                String quando = new SimpleDateFormat("dd/MM 'às' HH:mm", new Locale("pt", "BR")).format(new Date(f.lastModified()));
                info.setText("Slot " + slot + ": salvo em " + quando + (sel == SALVAR ? " (será substituído)" : ""));
            } else {
                info.setText("Slot " + slot + ": vazio");
            }
        } else if (sel == SAIR) {
            info.setText("Volta para a roda. O que não foi salvo se perde.");
        } else {
            info.setText(" ");
        }
    }

    private void confirmar() {
        switch (sel) {
            case SALVAR:
                lembrarSlot();
                Retro.enviar("SAVE_STATE_SLOT " + slot, 500);
                break;
            case CARREGAR:
                if (jogo != null && arquivoDoSlot(slot) == null) {
                    info.setText("Slot " + slot + " está vazio. Escolha outro com ←→.");
                    return;
                }
                lembrarSlot();
                Retro.enviar("LOAD_STATE_SLOT " + slot, 500);
                break;
            case SAIR:
                Retro.enviar("QUIT", 500);
                break;
            default:
                break;
        }
        fechar();
    }

    private void lembrarSlot() {
        if (jogo != null) prefs.edit().putInt("slot_" + jogo, slot).apply();
    }

    private void fechar() {
        finish();
        overridePendingTransition(0, 0);
    }

    /** Janela aberta agora (para o serviço fechá-la se o controle cair). */
    static MenuJogo aberta;

    @Override
    protected void onResume() {
        super.onResume();
        aberta = this;
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (aberta == this) aberta = null;
        // Nunca fica esquecida por cima da roda.
        if (!isFinishing()) fechar();
    }

    /** Fecha a janela, se houver uma aberta. */
    static void fecharSeAberta() {
        MenuJogo m = aberta;
        if (m != null && !m.isFinishing()) m.fechar();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_BUTTON_MODE:
                break;
            default:
                return super.dispatchKeyEvent(e);
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP:
                sel = (sel + linhas.length - 1) % linhas.length;
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                sel = (sel + 1) % linhas.length;
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                slot = slot <= 1 ? SLOTS : slot - 1;
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                slot = slot >= SLOTS ? 1 : slot + 1;
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_BUTTON_START:
                if (e.getRepeatCount() == 0) confirmar();
                return true;
            default: // B, voltar, MENU: volta ao jogo
                fechar();
                return true;
        }
        atualizar();
        return true;
    }
}
