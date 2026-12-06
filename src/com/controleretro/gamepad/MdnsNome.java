package com.controleretro.gamepad;

import android.content.Context;
import android.net.wifi.WifiManager;

import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Faz a TV box responder pelo nome "controle.local" na rede da casa (mDNS), para o QR e a
 * barra do navegador mostrarem um nome em vez do endereço numérico.
 */
final class MdnsNome {
    static final String NOME = "controle.local";
    private static final String GRUPO = "224.0.0.251";
    private static final int PORTA = 5353;

    private final Context ctx;
    private volatile boolean ligado;
    private MulticastSocket sock;
    private WifiManager.MulticastLock trava;

    MdnsNome(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    void ligar() {
        if (ligado) return;
        ligado = true;
        new Thread(new Runnable() {
            public void run() {
                while (ligado) {
                    try {
                        ouvir();
                    } catch (Exception e) {
                        try {
                            Thread.sleep(5000); // Wi-Fi caiu ou mudou: tenta de novo
                        } catch (InterruptedException ignorado) {
                        }
                    }
                }
            }
        }, "mdns").start();
    }

    void desligar() {
        ligado = false;
        if (sock != null) sock.close();
        if (trava != null && trava.isHeld()) trava.release();
    }

    private void ouvir() throws Exception {
        WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
        if (wm != null && trava == null) {
            trava = wm.createMulticastLock("controle-retro-mdns");
            trava.setReferenceCounted(false);
        }
        if (trava != null) trava.acquire();
        InetAddress grupo = InetAddress.getByName(GRUPO);
        MulticastSocket s = new MulticastSocket(null);
        s.setReuseAddress(true);
        s.bind(new InetSocketAddress(PORTA));
        NetworkInterface ni = interfaceDaRede();
        if (ni != null) s.joinGroup(new InetSocketAddress(grupo, PORTA), ni);
        else s.joinGroup(grupo);
        s.setTimeToLive(255);
        sock = s;
        anunciar(s, grupo);
        byte[] buf = new byte[1500];
        try {
            while (ligado) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                s.receive(p);
                int id = pergunta(buf, p.getLength());
                if (id < 0) continue;
                byte[] r = resposta(id);
                if (r == null) continue;
                boolean unicast = (id & 0x10000) != 0;
                if (unicast || p.getPort() != PORTA) s.send(new DatagramPacket(r, r.length, p.getAddress(), p.getPort()));
                else s.send(new DatagramPacket(r, r.length, grupo, PORTA));
            }
        } finally {
            s.close();
        }
    }

    private static NetworkInterface interfaceDaRede() {
        try {
            for (NetworkInterface ni : java.util.Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String n = ni.getName().toLowerCase(Locale.ROOT);
                if (ni.isUp() && (n.startsWith("wlan") || n.startsWith("eth"))) return ni;
            }
        } catch (Exception ignorado) {
        }
        return null;
    }

    /** Ao ligar, avisa a rede do nome (alguns celulares guardam isso). */
    private void anunciar(MulticastSocket s, InetAddress grupo) {
        byte[] r = resposta(0);
        if (r == null) return;
        try {
            s.send(new DatagramPacket(r, r.length, grupo, PORTA));
        } catch (Exception ignorado) {
        }
    }

    /**
     * Devolve o id da consulta (+0x10000 se pediu resposta direta) quando ela pergunta pelo
     * nosso nome (tipo A ou ANY); -1 nos outros casos.
     */
    private static int pergunta(byte[] b, int tam) {
        if (tam < 12) return -1;
        int id = ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
        if ((b[2] & 0x80) != 0) return -1; // é resposta, não pergunta
        int qd = ((b[4] & 0xFF) << 8) | (b[5] & 0xFF);
        int i = 12;
        for (int q = 0; q < qd && i < tam; q++) {
            StringBuilder nome = new StringBuilder();
            while (i < tam) {
                int len = b[i] & 0xFF;
                if (len == 0) { i++; break; }
                if ((len & 0xC0) != 0) { i += 2; break; } // ponteiro: não é o nosso formato simples
                if (nome.length() > 0) nome.append('.');
                nome.append(new String(b, i + 1, Math.min(len, tam - i - 1), StandardCharsets.US_ASCII));
                i += len + 1;
            }
            if (i + 4 > tam) return -1;
            int tipo = ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF);
            int classe = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
            i += 4;
            if (nome.toString().equalsIgnoreCase(NOME) && (tipo == 1 || tipo == 255))
                return id | ((classe & 0x8000) != 0 ? 0x10000 : 0);
        }
        return -1;
    }

    private static byte[] resposta(int idComFlag) {
        String ip = ServidorNavegador.enderecoLocal();
        if (ip == null) return null;
        byte[] end;
        try {
            InetAddress a = InetAddress.getByName(ip);
            if (!(a instanceof Inet4Address)) return null;
            end = a.getAddress();
        } catch (Exception e) {
            return null;
        }
        ByteBuffer r = ByteBuffer.allocate(512);
        r.putShort((short) (idComFlag & 0xFFFF)).putShort((short) 0x8400) // resposta autoritativa
                .putShort((short) 0).putShort((short) 1).putShort((short) 0).putShort((short) 0);
        for (String parte : NOME.split("\\.")) {
            byte[] p = parte.getBytes(StandardCharsets.US_ASCII);
            r.put((byte) p.length).put(p);
        }
        r.put((byte) 0);
        r.putShort((short) 1).putShort((short) 0x8001).putInt(120).putShort((short) 4).put(end);
        byte[] out = new byte[r.position()];
        System.arraycopy(r.array(), 0, out, 0, out.length);
        return out;
    }
}
