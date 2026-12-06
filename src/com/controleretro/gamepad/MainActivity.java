package com.controleretro.gamepad;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/** Transforma o celular num controle remoto Bluetooth (HID) da TV box. */
public class MainActivity extends Activity {

    private static final int PEDIDO_PERMISSAO = 1, PEDIDO_LIGAR_BT = 2;
    private static final int ID_RELATORIO = 1, ID_TECLADO = 2;

    /** Gamepad: 16 botões, direcional (hat) e um analógico X/Y parado no centro. */
    private static final byte[] DESCRITOR = bytes(
            0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x85, ID_RELATORIO,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01,
            0x75, 0x01, 0x95, 0x10, 0x81, 0x02,
            0x05, 0x01, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07, 0x35, 0x00,
            0x46, 0x3B, 0x01, 0x65, 0x14, 0x75, 0x04, 0x95, 0x01, 0x81, 0x42,
            0x65, 0x00, 0x75, 0x04, 0x95, 0x01, 0x81, 0x03,
            0x09, 0x30, 0x09, 0x31, 0x15, 0x81, 0x25, 0x7F,
            0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
            0xC0,
            // Teclado: o Pegasus (menu da box) ignora botões de controle, mas entende Enter e Esc.
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, ID_TECLADO,
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01,
            0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
            0x75, 0x08, 0x95, 0x01, 0x81, 0x03,
            0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x15, 0x00, 0x25, 0x65,
            0x75, 0x08, 0x95, 0x06, 0x81, 0x00,
            0xC0);

    private static final int TECLA_ENTER = 0x28, TECLA_ESC = 0x29;

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) b[i] = (byte) v[i];
        return b;
    }

    private BluetoothAdapter bt;
    private BluetoothHidDevice hid;
    private BluetoothDevice host, pendente;
    private boolean registrado, conectado, receptorLigado;
    private final byte[] relatorio = {0, 0, PadView.HAT_SOLTO, 0, 0};
    private final byte[] relatorioTeclado = new byte[8];

    private TextView status;
    private Button botaoConectar;
    private SharedPreferences prefs;

    private final Handler principal = new Handler(Looper.getMainLooper());
    /** Procurando a TV box sozinho (sem a lista aberta). */
    private boolean procurandoSozinho, naTela;
    private int tentativas;

    private AlertDialog dialogo;
    private ArrayAdapter<String> listaAdapter;
    private final List<BluetoothDevice> listaDevs = new ArrayList<>();
    private final List<String> listaNomes = new ArrayList<>();

    @Override
    protected void onCreate(Bundle salvo) {
        super.onCreate(salvo);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("controle", MODE_PRIVATE);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(0xFF101216);

        // Barra de cima: situação da conexão e o botão de conectar.
        LinearLayout barra = new LinearLayout(this);
        barra.setOrientation(LinearLayout.HORIZONTAL);
        barra.setGravity(Gravity.CENTER_VERTICAL);
        barra.setPadding(dp(18), dp(10), dp(12), dp(4));
        status = new TextView(this);
        status.setTextColor(0xFFB8BFCC);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        botaoConectar = new Button(this);
        botaoConectar.setText("Conectar");
        botaoConectar.setAllCaps(false);
        botaoConectar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        botaoConectar.setOnClickListener(cliqueConectar);
        barra.addView(status, new LinearLayout.LayoutParams(0, -2, 1f));
        barra.addView(botaoConectar, new LinearLayout.LayoutParams(-2, -2));
        raiz.addView(barra, new LinearLayout.LayoutParams(-1, -2));

        RemotoView remoto = new RemotoView(this);
        remoto.ouvinte = new PadView.Ouvinte() { public void mudou(int b, int h) { enviar(b, h); } };
        remoto.aoTeclado = new Runnable() { public void run() { abrirTeclado(); } };
        raiz.addView(remoto, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(raiz);
        esconderBarras();
        pedirPermissoes();
    }

    private final View.OnClickListener cliqueConectar = new View.OnClickListener() {
        public void onClick(View v) { abrirLista(); }
    };

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void esconderBarras() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean foco) {
        super.onWindowFocusChanged(foco);
        if (foco) esconderBarras();
    }

    private void aviso(String texto) {
        status.setText(texto);
    }

    // ---------- Permissões e Bluetooth ----------

    private String[] permissoes() {
        if (Build.VERSION.SDK_INT >= 31)
            return new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE};
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    private void pedirPermissoes() {
        List<String> faltam = new ArrayList<>();
        for (String p : permissoes())
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) faltam.add(p);
        if (faltam.isEmpty()) iniciar();
        else requestPermissions(faltam.toArray(new String[0]), PEDIDO_PERMISSAO);
    }

    @Override
    public void onRequestPermissionsResult(int pedido, String[] perms, int[] res) {
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            aviso("O app precisa da permissão \"Dispositivos por perto\" para virar controle.");
            botaoConectar.setText("Permitir");
            botaoConectar.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { pedirPermissoes(); } });
            return;
        }
        botaoConectar.setText("Conectar");
        botaoConectar.setOnClickListener(cliqueConectar);
        iniciar();
    }

    private void iniciar() {
        BluetoothManager m = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        bt = m == null ? null : m.getAdapter();
        if (bt == null) {
            aviso("Este celular não tem Bluetooth.");
            return;
        }
        if (!bt.isEnabled()) {
            aviso("Ligue o Bluetooth do celular.");
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), PEDIDO_LIGAR_BT);
            return;
        }
        if (!receptorLigado) {
            IntentFilter f = new IntentFilter();
            f.addAction(BluetoothDevice.ACTION_FOUND);
            f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
            f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(receptor, f, Context.RECEIVER_EXPORTED);
            else registerReceiver(receptor, f);
            receptorLigado = true;
        }
        if (hid == null) {
            aviso("Ativando o modo controle...");
            if (!bt.getProfileProxy(this, ouvinteProxy, BluetoothProfile.HID_DEVICE)) {
                semSuporte();
                return;
            }
            principal.postDelayed(new Runnable() {
                public void run() { if (!registrado) semSuporte(); }
            }, 8000);
        }
    }

    @Override
    protected void onActivityResult(int pedido, int resultado, Intent dados) {
        if (pedido == PEDIDO_LIGAR_BT) {
            if (bt != null && bt.isEnabled()) iniciar();
            else aviso("Sem Bluetooth ligado não dá para ser controle.");
        }
    }

    private final BluetoothProfile.ServiceListener ouvinteProxy = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int perfil, BluetoothProfile proxy) {
            hid = (BluetoothHidDevice) proxy;
            BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                    "Controle Retro", "Controle remoto da TV box", "Controle Retro",
                    (byte) (BluetoothHidDevice.SUBCLASS1_NONE | BluetoothHidDevice.SUBCLASS2_GAMEPAD), DESCRITOR);
            if (!hid.registerApp(sdp, null, null, getMainExecutor(), callback)) semSuporte();
        }

        @Override
        public void onServiceDisconnected(int perfil) {
            hid = null;
            registrado = false;
            conectado = false;
            aviso("Modo controle desligado.");
        }
    };

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice plugado, boolean reg) {
            registrado = reg;
            if (!reg) {
                conectado = false;
                aviso("Modo controle desligado. Feche e abra o app de novo.");
                return;
            }
            if (plugado != null) {
                hid.connect(plugado);
                return;
            }
            conectarSozinho();
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice d, int estado) {
            if (estado == BluetoothProfile.STATE_CONNECTED) {
                host = d;
                conectado = true;
                tentativas = 0;
                procurandoSozinho = false;
                prefs.edit().putString("ultimo", d.getAddress()).apply();
                aviso("● Conectado a " + nome(d));
                botaoConectar.setText("Trocar");
            } else if (estado == BluetoothProfile.STATE_CONNECTING) {
                aviso("Conectando a " + nome(d) + "...");
            } else if (estado == BluetoothProfile.STATE_DISCONNECTED) {
                if (host == null || d.equals(host)) {
                    boolean estava = conectado;
                    conectado = false;
                    botaoConectar.setText("Conectar");
                    if (estava || tentativas > 0) reconectarDepois(d);
                    else aviso("Não conectou em " + nome(d) + ". Toque abaixo para tentar de novo.");
                }
            }
        }

        @Override
        public void onGetReport(BluetoothDevice d, byte tipo, byte id, int tamanho) {
            hid.replyReport(d, tipo, id, id == ID_TECLADO ? relatorioTeclado : relatorio);
        }

        @Override
        public void onSetReport(BluetoothDevice d, byte tipo, byte id, byte[] dados) {
            hid.reportError(d, BluetoothHidDevice.ERROR_RSP_SUCCESS);
        }
    };

    private void enviar(int botoes, int hat) {
        relatorio[0] = (byte) (botoes & 0xFF);
        relatorio[1] = (byte) ((botoes >> 8) & 0xFF);
        relatorio[2] = (byte) hat;
        if (hid == null || !conectado || host == null) return;
        hid.sendReport(host, ID_RELATORIO, relatorio);

        // A também vira Enter e B vira Esc, para o menu da box (Pegasus).
        // Dentro do jogo, o serviço da box descarta essas duas teclas.
        byte k1 = 0, k2 = 0;
        if ((botoes & (1 << PadView.A)) != 0) k1 = (byte) TECLA_ENTER;
        if ((botoes & (1 << PadView.B)) != 0) {
            if (k1 == 0) k1 = (byte) TECLA_ESC; else k2 = (byte) TECLA_ESC;
        }
        if (k1 != relatorioTeclado[2] || k2 != relatorioTeclado[3]) {
            relatorioTeclado[2] = k1;
            relatorioTeclado[3] = k2;
            hid.sendReport(host, ID_TECLADO, relatorioTeclado);
        }
    }

    // ---------- Digitar na TV pelo teclado do celular ----------

    private boolean digitando;

    private void abrirTeclado() {
        if (!conectado) {
            aviso("Conecte à TV box antes de digitar.");
            return;
        }
        LinearLayout caixa = new LinearLayout(this);
        caixa.setOrientation(LinearLayout.VERTICAL);
        caixa.setPadding(dp(20), dp(8), dp(20), 0);
        TextView dica = new TextView(this);
        dica.setText("Na TV, deixe o campo de texto selecionado. O que você escrever aqui é digitado lá.");
        dica.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        final EditText campo = new EditText(this);
        campo.setMinLines(3);
        campo.setMaxLines(8);
        campo.setGravity(Gravity.TOP | Gravity.START);
        campo.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        campo.setText(prefs.getString("ultimo_texto", ""));
        campo.selectAll();
        final CheckBox enter = new CheckBox(this);
        enter.setText("Apertar Enter no final");
        enter.setChecked(prefs.getBoolean("enter_no_fim", false));
        caixa.addView(dica);
        caixa.addView(campo, new LinearLayout.LayoutParams(-1, -2));
        caixa.addView(enter);

        final AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Digitar na TV")
                .setView(caixa)
                .setPositiveButton("Enviar", null)
                .setNeutralButton("⌫ Apagar na TV", null)
                .setNegativeButton("Fechar", null)
                .create();
        d.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            public void onShow(android.content.DialogInterface di) {
                d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        String t = campo.getText().toString();
                        prefs.edit().putString("ultimo_texto", t).putBoolean("enter_no_fim", enter.isChecked()).apply();
                        digitar(t, enter.isChecked());
                        d.dismiss();
                    }
                });
                d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        digitarTeclas(new int[][]{{0, 0x2A}});   // Backspace, o diálogo continua aberto
                    }
                });
            }
        });
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface di) { esconderBarras(); }
        });
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        campo.requestFocus();
    }

    /** Converte um caractere em {modificador, tecla} do teclado americano. null = não dá para digitar. */
    private static int[] tecla(char c) {
        final int SHIFT = 0x02;
        if (c >= 'a' && c <= 'z') return new int[]{0, 0x04 + (c - 'a')};
        if (c >= 'A' && c <= 'Z') return new int[]{SHIFT, 0x04 + (c - 'A')};
        if (c >= '1' && c <= '9') return new int[]{0, 0x1E + (c - '1')};
        if (c == '0') return new int[]{0, 0x27};
        String simples = "\n\t -=[]\\;',./`";
        int[] cod = {0x28, 0x2B, 0x2C, 0x2D, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34, 0x36, 0x37, 0x38, 0x35};
        int i = simples.indexOf(c);
        if (i >= 0) return new int[]{0, cod[i]};
        String comShift = "!@#$%^&*()_+{}|:\"<>?~";
        int[] cod2 = {0x1E, 0x1F, 0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x2D, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34, 0x36, 0x37, 0x38, 0x35};
        i = comShift.indexOf(c);
        if (i >= 0) return new int[]{SHIFT, cod2[i]};
        return null;
    }

    private void digitar(String texto, boolean enterNoFim) {
        // Acentos viram letra simples (ã → a, ç → c): o teclado Bluetooth da box é o americano.
        String limpo = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        List<int[]> teclas = new ArrayList<>();
        for (int i = 0; i < limpo.length(); i++) {
            int[] t = tecla(limpo.charAt(i));
            if (t != null) teclas.add(t);
        }
        if (enterNoFim) teclas.add(new int[]{0, 0x28});
        if (teclas.isEmpty()) return;
        aviso("Digitando " + teclas.size() + " teclas na TV...");
        digitarTeclas(teclas.toArray(new int[0][]));
    }

    private void digitarTeclas(final int[][] teclas) {
        if (digitando || hid == null || !conectado || host == null) return;
        digitando = true;
        final BluetoothDevice alvo = host;
        new Thread(new Runnable() {
            public void run() {
                byte[] r = new byte[8];
                try {
                    for (int[] t : teclas) {
                        if (!conectado) break;
                        r[0] = (byte) t[0];
                        r[2] = (byte) t[1];
                        hid.sendReport(alvo, ID_TECLADO, r);
                        Thread.sleep(12);
                        r[0] = 0;
                        r[2] = 0;
                        hid.sendReport(alvo, ID_TECLADO, r);
                        Thread.sleep(12);
                    }
                } catch (InterruptedException ignorado) {
                } finally {
                    digitando = false;
                    runOnUiThread(new Runnable() {
                        public void run() { if (conectado) aviso("● Conectado a " + nome(alvo)); }
                    });
                }
            }
        }).start();
    }

    // ---------- Achar a TV box sozinho ----------

    private void semSuporte() {
        if (registrado) return;
        aviso("Este celular não aceita virar controle Bluetooth (o fabricante bloqueou essa função). Use outro celular Android.");
        botaoConectar.setVisibility(View.GONE);
    }

    /** É uma TV box / TV (e não fone, celular ou caixa de som)? */
    private static boolean ehTvBox(BluetoothDevice d) {
        String n = d.getName() == null ? "" : d.getName().toLowerCase();
        if (n.equals("w2") || n.contains("tv box") || n.contains("tvbox") || n.contains("tanix")) return true;
        BluetoothClass c = d.getBluetoothClass();
        if (c == null) return false;
        int dev = c.getDeviceClass();
        return dev == BluetoothClass.Device.AUDIO_VIDEO_SET_TOP_BOX
                || dev == BluetoothClass.Device.AUDIO_VIDEO_VIDEO_DISPLAY_AND_LOUDSPEAKER
                || dev == BluetoothClass.Device.AUDIO_VIDEO_VIDEO_MONITOR
                || dev == BluetoothClass.Device.AUDIO_VIDEO_VIDEO_CONFERENCING;
    }

    /** Conecta na última TV box, ou numa TV box já pareada, ou sai procurando. */
    private void conectarSozinho() {
        if (hid == null || !registrado || conectado) return;
        String ultimo = prefs.getString("ultimo", null);
        BluetoothDevice alvo = null;
        if (ultimo != null) {
            BluetoothDevice d = bt.getRemoteDevice(ultimo);
            if (d.getBondState() == BluetoothDevice.BOND_BONDED) alvo = d;
        }
        if (alvo == null) for (BluetoothDevice d : bt.getBondedDevices()) {
            if (ehTvBox(d)) { alvo = d; break; }
        }
        if (alvo != null) {
            aviso("Conectando a " + nome(alvo) + "...");
            hid.connect(alvo);
            return;
        }
        procurandoSozinho = true;
        aviso("Procurando a TV box...\nNa TV, abra \"Controle e ajustes\" > \"Parear celular como controle\".");
        bt.startDiscovery();
    }

    /** A conexão caiu: tenta de novo sozinho algumas vezes. */
    private void reconectarDepois(final BluetoothDevice d) {
        if (!naTela || tentativas >= 10) {
            tentativas = 0;
            aviso("Desconectado de " + nome(d) + ". Toque abaixo para conectar de novo.");
            return;
        }
        tentativas++;
        aviso("Reconectando a " + nome(d) + "...");
        principal.postDelayed(new Runnable() {
            public void run() {
                if (!conectado && hid != null && registrado) hid.connect(d);
            }
        }, 2500);
    }

    @Override
    protected void onResume() {
        super.onResume();
        naTela = true;
        if (hid != null && registrado && !conectado) conectarSozinho();
    }

    @Override
    protected void onPause() {
        super.onPause();
        naTela = false;
    }

    // ---------- Escolher a TV box ----------

    private String nome(BluetoothDevice d) {
        String n = d.getName();
        return (n == null || n.isEmpty()) ? d.getAddress() : n;
    }

    private void adicionar(BluetoothDevice d) {
        for (BluetoothDevice x : listaDevs) if (x.getAddress().equals(d.getAddress())) return;
        BluetoothClass c = d.getBluetoothClass();
        int maior = c == null ? BluetoothClass.Device.Major.UNCATEGORIZED : c.getMajorDeviceClass();
        boolean box = ehTvBox(d);
        // Esconde celulares, fones, relógios etc.: só interessa a TV box.
        if (!box && (maior == BluetoothClass.Device.Major.PHONE || maior == BluetoothClass.Device.Major.AUDIO_VIDEO
                || maior == BluetoothClass.Device.Major.WEARABLE || maior == BluetoothClass.Device.Major.HEALTH
                || maior == BluetoothClass.Device.Major.PERIPHERAL || maior == BluetoothClass.Device.Major.IMAGING)) return;
        String rotulo = (box ? "📺 " : "") + nome(d) + (d.getBondState() == BluetoothDevice.BOND_BONDED ? "  (já pareado)" : "");
        int pos = box ? 0 : listaDevs.size();
        listaDevs.add(pos, d);
        listaNomes.add(pos, rotulo);
        if (listaAdapter != null) listaAdapter.notifyDataSetChanged();
    }

    private void abrirLista() {
        if (bt == null || !bt.isEnabled()) {
            pedirPermissoes();
            return;
        }
        listaDevs.clear();
        listaNomes.clear();
        for (BluetoothDevice d : bt.getBondedDevices()) adicionar(d);
        listaAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, listaNomes);
        dialogo = new AlertDialog.Builder(this)
                .setTitle("Escolha a TV box (procurando...)")
                .setAdapter(listaAdapter, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface di, int i) {
                        bt.cancelDiscovery();
                        conectar(listaDevs.get(i));
                    }
                })
                .setNegativeButton("Cancelar", null)
                .setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                    public void onDismiss(android.content.DialogInterface di) {
                        bt.cancelDiscovery();
                        esconderBarras();
                    }
                })
                .show();
        bt.startDiscovery();
    }

    private void conectar(BluetoothDevice d) {
        if (hid == null || !registrado) {
            aviso("Aguarde, ativando o modo controle...");
            return;
        }
        if (host != null && conectado && !host.equals(d)) hid.disconnect(host);
        aviso("Conectando a " + nome(d) + "... Se a TV pedir, confirme com o controle remoto.");
        if (d.getBondState() == BluetoothDevice.BOND_BONDED) {
            hid.connect(d);
        } else {
            pendente = d;
            d.createBond();
        }
    }

    private final BroadcastReceiver receptor = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String acao = i.getAction();
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (BluetoothDevice.ACTION_FOUND.equals(acao)) {
                if (d != null && procurandoSozinho && ehTvBox(d)) {
                    procurandoSozinho = false;
                    bt.cancelDiscovery();
                    conectar(d);
                    return;
                }
                if (d != null && d.getName() != null && dialogo != null && dialogo.isShowing()) adicionar(d);
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(acao)) {
                if (d == null || pendente == null || !d.equals(pendente)) return;
                int estado = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE);
                if (estado == BluetoothDevice.BOND_BONDED) {
                    pendente = null;
                    if (hid != null) hid.connect(d);
                } else if (estado == BluetoothDevice.BOND_NONE) {
                    pendente = null;
                    aviso("O pareamento não foi aceito. Tente de novo, ou pareie a W2 nas configurações de Bluetooth do celular e volte aqui.");
                }
            } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(acao)) {
                if (procurandoSozinho) {
                    procurandoSozinho = false;
                    aviso("Não achei a TV box. Na TV, abra \"Controle e ajustes\" > \"Parear celular como controle\" e toque abaixo.");
                }
                if (dialogo != null && dialogo.isShowing())
                    dialogo.setTitle(listaDevs.isEmpty()
                            ? "Nenhuma TV box achada. Deixe a box visível e tente de novo."
                            : "Escolha a TV box");
            }
        }
    };

    @Override
    protected void onDestroy() {
        super.onDestroy();
        principal.removeCallbacksAndMessages(null);
        if (receptorLigado) unregisterReceiver(receptor);
        if (hid != null) {
            hid.unregisterApp();
            bt.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
        }
    }
}
