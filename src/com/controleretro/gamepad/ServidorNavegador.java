package com.controleretro.gamepad;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Na TV box: controle pelo navegador de qualquer celular, na rede da casa.
 *
 * - GET /           a página do controle (assets/controle.html)
 * - WebSocket /ws   "c:1234" (código da TV), "p:N" (jogador 1-4), "b:máscara" (controle de jogo),
 *                   "k:tecla:1|0" (controle remoto), "t:texto" (digitar na TV)
 *
 * Na roda (e na mini janela) os botões viram teclas de verdade, pelo ADB da própria box.
 * Dentro do jogo, vão para o "controle pela rede" do RetroArch: UDP 55400 + (jogador - 1).
 * Só aceita celulares da rede local que digitaram o código que aparece na TV.
 */
final class ServidorNavegador {
    static final int PORTA = 8080;
    private static final int PORTA_RETRO = 55400;
    private static final int RETRO_DEVICE_JOYPAD = 1;
    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    /** Ids do RetroPad usados para navegar quando não há jogo na frente. */
    private static final int R_B = 0, R_START = 3, R_CIMA = 4, R_BAIXO = 5, R_ESQ = 6, R_DIR = 7, R_A = 8;

    /** Teclas do Linux, como o receptor do controle remoto da box as traduz (28 = OK do controle). */
    private static final int K_CIMA = 103, K_BAIXO = 108, K_ESQ = 105, K_DIR = 106, K_OK = 28, K_VOLTAR = 158,
            K_VOL_MAIS = 115, K_VOL_MENOS = 114, K_MUDO = 113, K_APAGAR = 14;

    private final TeclaMenu servico;
    private final AdbLocal adb;
    private final String dispositivo;
    final String codigo;
    private final List<Conexao> conexoes = new ArrayList<>();
    private ServerSocket servidor;
    private DatagramSocket udp;
    private volatile boolean ligado;
    private volatile boolean emJogo;
    private volatile String naFrente = "";
    private volatile long bloqueadoAte;
    private volatile int errosSeguidos;

    ServidorNavegador(TeclaMenu servico) {
        this.servico = servico;
        this.adb = new AdbLocal(servico);
        this.dispositivo = acharReceptor();
        this.codigo = codigoDestaLigada(servico);
    }

    void ligar() {
        if (ligado) return;
        ligado = true;
        new Thread(new Runnable() {
            public void run() {
                adb.pronto(); // já deixa o shell aberto (e gera a chave na primeira vez)
                try {
                    udp = new DatagramSocket();
                    servidor = new ServerSocket(PORTA);
                    while (ligado) {
                        final Socket s = servidor.accept();
                        new Thread(new Runnable() {
                            public void run() {
                                atender(s);
                            }
                        }).start();
                    }
                } catch (IOException e) {
                    ligado = false;
                }
            }
        }, "servidor-navegador").start();
    }

    void desligar() {
        ligado = false;
        try {
            if (servidor != null) servidor.close();
        } catch (IOException ignorado) {
        }
    }

    /** O app na frente mudou (avisado pelo serviço). */
    void telaMudou(String pacote) {
        naFrente = pacote;
        boolean jogo = TeclaMenu.RETROARCH.equals(pacote);
        if (jogo == emJogo) return;
        emJogo = jogo;
        final String msg = "modo:" + (jogo ? "jogo" : "roda");
        new Thread(new Runnable() {
            public void run() {
                avisarTodos(msg); // rede: nunca na thread principal
            }
        }).start();
    }

    /** O mesmo código enquanto a box não reiniciar (o serviço pode recomeçar sozinho). */
    private static String codigoDestaLigada(android.content.Context ctx) {
        int boot = android.provider.Settings.Global.getInt(ctx.getContentResolver(), "boot_count", -1);
        android.content.SharedPreferences p = ctx.getSharedPreferences("navegador", android.content.Context.MODE_PRIVATE);
        String c = p.getString("codigo", null);
        if (c != null && boot != -1 && p.getInt("boot", -2) == boot) return c;
        c = String.format(Locale.ROOT, "%04d", new SecureRandom().nextInt(10000));
        p.edit().putString("codigo", c).putInt("boot", boot).apply();
        return c;
    }

    /** O receptor do controle remoto (/dev/input/eventN chamado ir_keypad). */
    private static String acharReceptor() {
        try {
            File[] lista = new File("/sys/class/input").listFiles();
            if (lista != null) for (File f : lista) {
                if (!f.getName().startsWith("event")) continue;
                File nome = new File(f, "device/name");
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(nome));
                String n = r.readLine();
                r.close();
                if ("ir_keypad".equals(n)) return "/dev/input/" + f.getName();
            }
        } catch (Exception ignorado) {
        }
        return "/dev/input/event3";
    }

    // ---------- HTTP ----------

    private static String lerLinha(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) throw new IOException("linha grande");
        }
        if (c == -1 && b.size() == 0) return null;
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    /** Só celulares da rede da casa (endereços privados). */
    private static boolean daRedeLocal(InetAddress a) {
        return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress();
    }

    private void atender(Socket s) {
        try {
            if (!daRedeLocal(s.getInetAddress())) {
                s.close();
                return;
            }
            s.setTcpNoDelay(true);
            s.setSoTimeout(15000);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            String pedido = lerLinha(in);
            if (pedido == null) {
                s.close();
                return;
            }
            String chave = null;
            String linha;
            while ((linha = lerLinha(in)) != null && !linha.isEmpty()) {
                int i = linha.indexOf(':');
                if (i > 0 && linha.substring(0, i).trim().equalsIgnoreCase("Sec-WebSocket-Key"))
                    chave = linha.substring(i + 1).trim();
            }
            String[] p = pedido.split(" ");
            String caminho = p.length > 1 ? p[1] : "/";
            if (caminho.startsWith("/ws") && chave != null) {
                abrirWebSocket(s, in, out, chave);
            } else if (caminho.equals("/") || caminho.startsWith("/?") || caminho.startsWith("/index")) {
                responder(out, "200 OK", "text/html; charset=utf-8", pagina());
                s.close();
            } else {
                responder(out, "404 Not Found", "text/plain", "nada aqui".getBytes(StandardCharsets.UTF_8));
                s.close();
            }
        } catch (Exception e) {
            try {
                s.close();
            } catch (IOException ignorado) {
            }
        }
    }

    private byte[] pagina() throws IOException {
        InputStream in = servico.getAssets().open("controle.html");
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }

    private static void responder(OutputStream out, String status, String tipo, byte[] corpo) throws IOException {
        String cab = "HTTP/1.1 " + status + "\r\nContent-Type: " + tipo + "\r\nContent-Length: " + corpo.length
                + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n";
        out.write(cab.getBytes(StandardCharsets.UTF_8));
        out.write(corpo);
        out.flush();
    }

    // ---------- WebSocket ----------

    private final class Conexao {
        final OutputStream out;
        boolean liberado;
        int jogador; // 0 = ainda não escolheu
        int botoes;

        Conexao(OutputStream out) {
            this.out = out;
        }

        synchronized void enviar(String texto) {
            try {
                byte[] d = texto.getBytes(StandardCharsets.UTF_8);
                out.write(0x81);
                if (d.length < 126) out.write(d.length);
                else {
                    out.write(126);
                    out.write((d.length >> 8) & 0xFF);
                    out.write(d.length & 0xFF);
                }
                out.write(d);
                out.flush();
            } catch (IOException ignorado) {
            }
        }
    }

    private void abrirWebSocket(Socket s, InputStream in, OutputStream out, String chave) throws Exception {
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        String aceite = android.util.Base64.encodeToString(
                sha1.digest((chave + GUID).getBytes(StandardCharsets.UTF_8)), android.util.Base64.NO_WRAP);
        out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + aceite + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
        s.setSoTimeout(30000); // a página manda "ping" a cada 10 s

        Conexao c = new Conexao(out);
        synchronized (conexoes) {
            conexoes.add(c);
        }
        int erros = 0;
        try {
            while (true) {
                int b0 = in.read();
                int b1 = in.read();
                if (b0 < 0 || b1 < 0) break;
                int op = b0 & 0x0F;
                long tam = b1 & 0x7F;
                if (tam == 126) tam = (in.read() << 8) | in.read();
                else if (tam == 127) {
                    tam = 0;
                    for (int i = 0; i < 8; i++) tam = (tam << 8) | in.read();
                }
                if (tam > 8192) break;
                byte[] mascara = new byte[4];
                if ((b1 & 0x80) != 0) lerTudo(in, mascara);
                byte[] dados = new byte[(int) tam];
                lerTudo(in, dados);
                if ((b1 & 0x80) != 0) for (int i = 0; i < dados.length; i++) dados[i] ^= mascara[i % 4];
                if (op == 8) break;
                if (op != 1) continue;
                String msg = new String(dados, StandardCharsets.UTF_8);
                if (!c.liberado) {
                    if (msg.startsWith("c:") && System.currentTimeMillis() < bloqueadoAte) {
                        c.enviar("acesso:espera");
                        continue;
                    }
                    if (msg.startsWith("c:") && msg.substring(2).trim().equals(codigo)) {
                        errosSeguidos = 0;
                        c.liberado = true;
                        c.enviar("acesso:ok");
                        c.enviar("modo:" + (emJogo ? "jogo" : "roda"));
                        c.enviar(ocupados());
                    } else if (msg.startsWith("c:")) {
                        c.enviar("acesso:erro");
                        // Chutes demais (de qualquer celular): trava por 1 minuto.
                        if (++errosSeguidos >= 8) {
                            errosSeguidos = 0;
                            bloqueadoAte = System.currentTimeMillis() + 60000;
                        }
                        if (++erros >= 5) break;
                    }
                    continue;
                }
                tratar(c, msg);
            }
        } catch (IOException ignorado) {
        } finally {
            soltarTudo(c);
            synchronized (conexoes) {
                conexoes.remove(c);
            }
            avisarTodos(ocupados());
            try {
                s.close();
            } catch (IOException ignorado) {
            }
        }
    }

    private static void lerTudo(InputStream in, byte[] b) throws IOException {
        int lido = 0;
        while (lido < b.length) {
            int n = in.read(b, lido, b.length - lido);
            if (n < 0) throw new IOException("fim");
            lido += n;
        }
    }

    private String ocupados() {
        StringBuilder sb = new StringBuilder("ocupados:");
        synchronized (conexoes) {
            boolean primeiro = true;
            for (Conexao x : conexoes)
                if (x.jogador > 0) {
                    if (!primeiro) sb.append(',');
                    sb.append(x.jogador);
                    primeiro = false;
                }
        }
        return sb.toString();
    }

    private void avisarTodos(String msg) {
        List<Conexao> copia;
        synchronized (conexoes) {
            copia = new ArrayList<>(conexoes);
        }
        for (Conexao x : copia) if (x.liberado) x.enviar(msg);
    }

    private void tratar(Conexao c, String msg) {
        if (msg.startsWith("p:")) {
            int j;
            try {
                j = Integer.parseInt(msg.substring(2).trim());
            } catch (NumberFormatException e) {
                return;
            }
            if (j < 1 || j > 4) return;
            synchronized (conexoes) {
                for (Conexao x : conexoes)
                    if (x != c && x.jogador == j) {
                        c.enviar("erro:Jogador " + j + " já está com outro celular.");
                        return;
                    }
            }
            soltarTudo(c);
            c.jogador = j;
            c.enviar("ok:" + j);
            avisarTodos(ocupados());
        } else if (msg.startsWith("b:")) {
            int novo;
            try {
                novo = Integer.parseInt(msg.substring(2).trim());
            } catch (NumberFormatException e) {
                return;
            }
            int mudou = novo ^ c.botoes;
            c.botoes = novo;
            if (mudou == 0) return;
            if (emJogo && c.jogador > 0) {
                for (int id = 0; id < 16; id++)
                    if ((mudou & (1 << id)) != 0) mandarRetro(c.jogador, id, (novo & (1 << id)) != 0);
            } else {
                // Sem jogo na frente: o controle de jogo navega como controle remoto.
                int[][] mapa = {{R_CIMA, K_CIMA}, {R_BAIXO, K_BAIXO}, {R_ESQ, K_ESQ}, {R_DIR, K_DIR},
                        {R_A, K_OK}, {R_START, K_OK}, {R_B, K_VOLTAR}};
                for (int[] m : mapa)
                    if ((mudou & (1 << m[0])) != 0) tecla(m[1], (novo & (1 << m[0])) != 0);
            }
        } else if (msg.startsWith("k:")) {
            String[] p = msg.split(":");
            if (p.length < 3) return;
            boolean desce = "1".equals(p[2]);
            int k = 0;
            switch (p[1]) {
                case "cima": k = K_CIMA; break;
                case "baixo": k = K_BAIXO; break;
                case "esq": k = K_ESQ; break;
                case "dir": k = K_DIR; break;
                case "ok": k = K_OK; break;
                case "voltar": k = K_VOLTAR; break;
                case "volmais": k = K_VOL_MAIS; break;
                case "volmenos": k = K_VOL_MENOS; break;
                case "mudo": k = K_MUDO; break;
                case "apagar": k = K_APAGAR; break;
                case "enter":
                    if (desce) adb.comando("input keyevent 66"); // Enter de verdade (o receptor não tem)
                    return;
                case "inicio":
                    if (desce) servico.abrirLauncherDeFora();
                    return;
                case "menu":
                    if (desce) servico.abrirMenuDoJogo();
                    return;
                default:
                    return;
            }
            tecla(k, desce);
        } else if (msg.startsWith("t:")) {
            digitar(msg.substring(2));
        }
    }

    private void tecla(int codigo, boolean desce) {
        String d = dispositivo;
        adb.comando("sendevent " + d + " 1 " + codigo + " " + (desce ? 1 : 0) + ";sendevent " + d + " 0 0 0");
    }

    /** Digita na TV (input text). Acentos viram letra simples. */
    private void digitar(String texto) {
        String limpo = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < limpo.length() && sb.length() < 2000; i++) {
            char ch = limpo.charAt(i);
            if (ch == ' ') sb.append("%s");
            else if (ch >= 33 && ch < 127) {
                if ("\\'\"`$&|;<>()*?!#~{}[]%".indexOf(ch) >= 0) sb.append('\\');
                sb.append(ch);
            }
        }
        if (sb.length() > 0) adb.comando("input text " + sb);
    }

    private void soltarTudo(Conexao c) {
        if (c.jogador > 0 && emJogo)
            for (int id = 0; id < 16; id++)
                if ((c.botoes & (1 << id)) != 0) mandarRetro(c.jogador, id, false);
        c.botoes = 0;
    }

    /** struct remote_message { int port; int device; int index; int id; uint16_t state; } */
    private void mandarRetro(int jogador, int id, boolean apertado) {
        try {
            ByteBuffer b = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN);
            b.putInt(jogador - 1).putInt(RETRO_DEVICE_JOYPAD).putInt(0).putInt(id).putShort((short) (apertado ? 1 : 0));
            byte[] d = b.array();
            udp.send(new DatagramPacket(d, d.length, InetAddress.getByName("127.0.0.1"), PORTA_RETRO + jogador - 1));
        } catch (Exception ignorado) {
        }
    }

    /** Endereço da box na rede da casa. */
    static String enderecoLocal() {
        try {
            String melhor = null;
            for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : java.util.Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof java.net.Inet4Address) || a.isLoopbackAddress()) continue;
                    String nome = ni.getName().toLowerCase(Locale.ROOT);
                    if (nome.startsWith("wlan") || nome.startsWith("ap") || nome.startsWith("eth")) return a.getHostAddress();
                    if (melhor == null) melhor = a.getHostAddress();
                }
            }
            return melhor;
        } catch (Exception e) {
            return null;
        }
    }
}
