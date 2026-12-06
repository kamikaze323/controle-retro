package com.controleretro.gamepad;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Na TV box: quando um jogo do RetroArch está aberto e alguém aperta o botão MENU/SAIR
 * (BUTTON_MODE, o botão central dos controles), abre a mini janela do jogo.
 */
public class TeclaMenu extends AccessibilityService {
    static final String RETROARCH = "com.retroarch";
    private String pacote = "";
    private long ultimo;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.getPackageName() != null) {
            String p = e.getPackageName().toString();
            if (!p.equals("com.android.systemui")) pacote = p;
        }
    }

    @Override
    public void onInterrupt() {
    }

    private String pacoteNaFrente() {
        try {
            AccessibilityNodeInfo raiz = getRootInActiveWindow();
            if (raiz != null && raiz.getPackageName() != null) return raiz.getPackageName().toString();
        } catch (Exception ignorado) {
        }
        return pacote;
    }

    @Override
    protected boolean onKeyEvent(KeyEvent k) {
        int codigo = k.getKeyCode();
        if (codigo == KeyEvent.KEYCODE_ENTER || codigo == KeyEvent.KEYCODE_ESCAPE) {
            // O celular manda Enter/Esc junto com A/B só para o Pegasus.
            // No jogo e na mini janela eles duplicariam o botão, então somem aqui.
            if (k.getDeviceId() <= 0 || k.getDevice() == null || k.getDevice().isVirtual()) return false;
            String f = pacoteNaFrente();
            return RETROARCH.equals(f) || getPackageName().equals(f);
        }
        if (codigo != KeyEvent.KEYCODE_BUTTON_MODE) return false;
        String frente = pacoteNaFrente();
        Log.i("ControleRetro", "MENU apertado, na frente: " + frente);
        if (!RETROARCH.equals(frente)) return false;
        long agora = SystemClock.uptimeMillis();
        if (k.getAction() == KeyEvent.ACTION_DOWN && k.getRepeatCount() == 0 && agora - ultimo > 800) {
            ultimo = agora;
            new Thread(new Runnable() {
                public void run() {
                    // Pergunta o nome do jogo antes de o RetroArch pausar por perder o foco.
                    String status = Retro.perguntar("GET_STATUS", 300);
                    Intent i = new Intent(TeclaMenu.this, MenuJogo.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                            .putExtra("status", status);
                    startActivity(i);
                }
            }).start();
        }
        return true; // o RetroArch não recebe este botão
    }
}
