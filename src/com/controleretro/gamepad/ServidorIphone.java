package com.controleretro.gamepad;

import android.content.Context;

import java.io.ByteArrayOutputStream;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Na TV box: controle pelo navegador (iPhone ou qualquer celular) para os jogadores 2 a 4.
 *
 * - GET /        devolve a página do controle (assets/controle.html)
 * - WebSocket /ws  recebe "p:2" (escolhe o jogador) e "b:<máscara>" (botões apertados)
 *
 * Os botões vão para o "controle pela rede" do RetroArch (network_remote), um UDP por
 * jogador na porta 55400 + (jogador - 1). Só funciona com um jogo aberto.
 */
final class ServidorIphone {
    static final int PORTA = 8080;
    private static final int PORTA_RETRO = 55400;
    private static final int RETRO_DEVICE_JOYPAD = 1;
    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    private final Context ctx;
    private final List<Conexao> conexoes = new ArrayList<>();
    private ServerSocket servidor;
    private DatagramSocket udp;
    private volatile boolean ligado;

    ServidorIphone(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    void ligar() {
        if (ligado) return;
        ligado = true;
        new Thread(new Runnable() {
            public void run() {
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
        }, "servidor-iphone").start();
    }

    void desligar() {
        ligado = false;
        try {
            if (servidor != null) servidor.close();
        } catch (IOException ignorado) {
        }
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

    private void atender(Socket s) {
        try {
            s.setTcpNoDelay(true);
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
        InputStream in = ctx.getAssets().open("controle.html");
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }

    private static void responder(OutputStream out, String status, String tipo, byte[] corpo) throws IOException {
        String cab = "HTTP/1.1 " + status + "\r\nContent-Type: " + tipo + "\r\nContent-Length: " + corpo.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        out.write(cab.getBytes(StandardCharsets.UTF_8));
        out.write(corpo);
        out.flush();
    }

    // ---------- WebSocket ----------

    private final class Conexao {
        final Socket s;
        final OutputStream out;
        int jogador; // 0 = ainda não escolheu
        int botoes;

        Conexao(Socket s, OutputStream out) {
            this.s = s;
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

        Conexao c = new Conexao(s, out);
        synchronized (conexoes) {
            conexoes.add(c);
        }
        c.enviar(ocupados());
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
                if (tam > 4096) break;
                byte[] mascara = new byte[4];
                if ((b1 & 0x80) != 0) lerTudo(in, mascara);
                byte[] dados = new byte[(int) tam];
                lerTudo(in, dados);
                if ((b1 & 0x80) != 0) for (int i = 0; i < dados.length; i++) dados[i] ^= mascara[i % 4];
                if (op == 8) break;
                if (op == 9) continue;
                if (op == 1) tratar(c, new String(dados, StandardCharsets.UTF_8));
            }
        } catch (IOException ignorado) {
        } finally {
            soltarTudo(c);
            synchronized (conexoes) {
                conexoes.remove(c);
            }
            avisarTodos();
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

    private void avisarTodos() {
        String msg = ocupados();
        List<Conexao> copia;
        synchronized (conexoes) {
            copia = new ArrayList<>(conexoes);
        }
        for (Conexao x : copia) x.enviar(msg);
    }

    private void tratar(Conexao c, String msg) {
        if (msg.startsWith("p:")) {
            int j;
            try {
                j = Integer.parseInt(msg.substring(2).trim());
            } catch (NumberFormatException e) {
                return;
            }
            if (j < 2 || j > 4) return;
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
            avisarTodos();
        } else if (msg.startsWith("b:") && c.jogador > 0) {
            int novo;
            try {
                novo = Integer.parseInt(msg.substring(2).trim());
            } catch (NumberFormatException e) {
                return;
            }
            int mudou = novo ^ c.botoes;
            c.botoes = novo;
            for (int id = 0; id < 16; id++)
                if ((mudou & (1 << id)) != 0) mandarRetro(c.jogador, id, (novo & (1 << id)) != 0);
        }
    }

    private void soltarTudo(Conexao c) {
        if (c.jogador > 0)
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

    /** Endereço da box na rede (Wi-Fi da casa ou rede criada pela box). */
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
