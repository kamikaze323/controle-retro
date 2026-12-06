package com.controleretro.gamepad;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Na TV box:
 * - abre a mini janela do jogo quando o botão MENU (BUTTON_MODE) é apertado no RetroArch;
 * - avisa na TV quando um controle conecta ou sai;
 * - acompanha a ordem dos jogadores. O RetroArch dá o Jogador 1 a quem aperta um botão
 *   primeiro dentro do jogo, o 2 ao segundo, e assim por diante; aqui seguimos a mesma regra.
 */
public class TeclaMenu extends AccessibilityService implements InputManager.InputDeviceListener {
    static final String RETROARCH = "com.retroarch";

    /** Nomes dos jogadores na ordem do jogo atual (lido pela mini janela). */
    static final List<String> JOGADORES = new ArrayList<>();
    private static final List<Integer> ORDEM = new ArrayList<>();

    private String pacote = "";
    private long ultimo;
    private InputManager im;
    private final Handler principal = new Handler(Looper.getMainLooper());

    // ---------- Controles conectados ----------

    static boolean ehControle(InputDevice d) {
        return d != null && !d.isVirtual()
                && (d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD;
    }

    private int controlesConectados() {
        int n = 0;
        for (int id : InputDevice.getDeviceIds()) if (ehControle(InputDevice.getDevice(id))) n++;
        return n;
    }

    private void aviso(final String texto) {
        principal.post(new Runnable() {
            public void run() {
                Toast.makeText(TeclaMenu.this, texto, Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Controle pelo navegador (qualquer celular na rede da casa, com o código da TV). */
    private ServidorNavegador servidor;
    private MdnsNome nome;

    /** A cada minuto confere se o endereço da box mudou e refaz o QR do navegador. */
    private final Runnable vigiarEndereco = new Runnable() {
        public void run() {
            final String codigo = servidor.codigo;
            new Thread(new Runnable() {
                public void run() {
                    QrNavegador.atualizar(codigo);
                }
            }).start();
            principal.postDelayed(this, 60000);
        }
    };

    @Override
    protected void onServiceConnected() {
        im = (InputManager) getSystemService(Context.INPUT_SERVICE);
        if (im != null) im.registerInputDeviceListener(this, principal);
        servidor = new ServidorNavegador(this);
        servidor.ligar();
        nome = new MdnsNome(this);
        nome.ligar();
        pacote = pacoteNaFrente();
        servidor.telaMudou(pacote);
        principal.post(vigiarEndereco);
    }

    @Override
    public void onDestroy() {
        if (im != null) im.unregisterInputDeviceListener(this);
        principal.removeCallbacks(vigiarEndereco);
        if (servidor != null) servidor.desligar();
        if (nome != null) nome.desligar();
        super.onDestroy();
    }

    @Override
    public void onInputDeviceAdded(int id) {
        InputDevice d = InputDevice.getDevice(id);
        if (!ehControle(d)) return;
        int n = controlesConectados();
        aviso("🎮 " + d.getName() + " conectado. " + (n == 1 ? "1 controle pronto." : n + " controles prontos."));
    }

    @Override
    public void onInputDeviceRemoved(int id) {
        int i = ORDEM.indexOf(id);
        if (i >= 0) {
            aviso("Jogador " + (i + 1) + " (" + JOGADORES.get(i) + ") desconectou.");
        }
        // Controle caiu com a janela de pausa aberta: fecha para não travar a tela.
        MenuJogo.fecharSeAberta();
    }

    @Override
    public void onInputDeviceChanged(int id) {
    }

    // ---------- Qual app está na frente ----------

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String p = e.getPackageName().toString();
        if (p.equals("com.android.systemui")) return;
        boolean jogoNovo = RETROARCH.equals(p) && !RETROARCH.equals(pacote) && !getPackageName().equals(pacote);
        pacote = p;
        if (servidor != null) servidor.telaMudou(p);
        if (jogoNovo) {
            // Um jogo começou (não é só a volta da mini janela): a ordem recomeça, como no RetroArch.
            ORDEM.clear();
            JOGADORES.clear();
            if (controlesConectados() > 1)
                aviso("Cada jogador aperte START, um de cada vez: o primeiro é o Jogador 1.");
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

    private void anotarJogador(KeyEvent k) {
        if (k.getAction() != KeyEvent.ACTION_DOWN || !RETROARCH.equals(pacote)) return;
        InputDevice d = k.getDevice();
        if (!ehControle(d) || ORDEM.contains(k.getDeviceId())) return;
        ORDEM.add(k.getDeviceId());
        JOGADORES.add(d.getName());
        if (controlesConectados() > 1 || ORDEM.size() > 1)
            aviso("Jogador " + ORDEM.size() + ": " + d.getName());
    }

    // ---------- Botões ----------

    static final String LAUNCHER_DA_BOX = "com.gathin.tvhome";

    /** Abre o launcher normal da TV box (não o Pegasus, que também é uma tela inicial). */
    private void abrirLauncher() {
        Intent casa = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        // O launcher da Tanix W2 primeiro; os outros "inícios" (câmera, Daijishō) só se ele faltar.
        try {
            startActivity(new Intent(casa).setPackage(LAUNCHER_DA_BOX)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            return;
        } catch (Exception ignorado) {
        }
        for (ResolveInfo r : getPackageManager().queryIntentActivities(casa, 0)) {
            String pkg = r.activityInfo.packageName;
            if (pkg.startsWith("org.pegasus_frontend") || pkg.equals("com.android.tv.settings")
                    || pkg.equals("com.android.settings") || pkg.contains("fallbackhome")) continue;
            try {
                startActivity(new Intent(casa).setClassName(pkg, r.activityInfo.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
                return;
            } catch (Exception ignorado) {
            }
        }
        performGlobalAction(GLOBAL_ACTION_HOME);
    }

    /**
     * Botões extras do controle remoto do celular, que chegam como botões de controle
     * que nenhum jogo usa: C = volume +, Z = volume −, THUMBL = launcher da TV box, THUMBR = mudo.
     */
    private boolean botaoDoRemoto(KeyEvent k) {
        int codigo = k.getKeyCode();
        if (codigo != KeyEvent.KEYCODE_BUTTON_C && codigo != KeyEvent.KEYCODE_BUTTON_Z
                && codigo != KeyEvent.KEYCODE_BUTTON_THUMBL && codigo != KeyEvent.KEYCODE_BUTTON_THUMBR) return false;
        if (k.getAction() != KeyEvent.ACTION_DOWN) return true;
        AudioManager som = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        switch (codigo) {
            case KeyEvent.KEYCODE_BUTTON_C:
                if (som != null) som.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                break;
            case KeyEvent.KEYCODE_BUTTON_Z:
                if (som != null) som.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                break;
            case KeyEvent.KEYCODE_BUTTON_THUMBR:
                if (som != null) som.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
                break;
            default:
                MenuJogo.fecharSeAberta();
                abrirLauncher();
                break;
        }
        return true;
    }

    @Override
    protected boolean onKeyEvent(KeyEvent k) {
        anotarJogador(k);
        int codigo = k.getKeyCode();
        if (codigo == KeyEvent.KEYCODE_ENTER || codigo == KeyEvent.KEYCODE_ESCAPE) {
            // O celular manda Enter/Esc junto com A/B só para o Pegasus.
            // No jogo e na mini janela eles duplicariam o botão, então somem aqui.
            if (k.getDeviceId() <= 0 || k.getDevice() == null || k.getDevice().isVirtual()) return false;
            String f = pacoteNaFrente();
            return RETROARCH.equals(f) || getPackageName().equals(f);
        }
        if (botaoDoRemoto(k)) return true;
        if (codigo != KeyEvent.KEYCODE_BUTTON_MODE) return false;
        if (!RETROARCH.equals(pacoteNaFrente())) return false;
        if (k.getAction() == KeyEvent.ACTION_DOWN && k.getRepeatCount() == 0) abrirMenuDoJogo();
        return true; // o RetroArch não recebe este botão
    }

    /** Abre a mini janela do jogo (botão MENU do celular ou do navegador). */
    void abrirMenuDoJogo() {
        if (!RETROARCH.equals(pacoteNaFrente())) return;
        long agora = SystemClock.uptimeMillis();
        if (agora - ultimo > 800) {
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
    }

    /** Início pelo navegador (chamado de outra thread). */
    void abrirLauncherDeFora() {
        principal.post(new Runnable() {
            public void run() {
                MenuJogo.fecharSeAberta();
                abrirLauncher();
            }
        });
    }
}
