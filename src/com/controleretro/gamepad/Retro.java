package com.controleretro.gamepad;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

/** Conversa com o RetroArch pela porta de comandos de rede (UDP 55355, só na própria box). */
final class Retro {
    private static final int PORTA = 55355;

    private Retro() {
    }

    /** Envia um comando depois de um tempo (para o RetroArch voltar ao primeiro plano antes). */
    static void enviar(final String comando, final long atrasoMs) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    if (atrasoMs > 0) Thread.sleep(atrasoMs);
                    DatagramSocket s = new DatagramSocket();
                    byte[] b = comando.getBytes(StandardCharsets.UTF_8);
                    s.send(new DatagramPacket(b, b.length, InetAddress.getByName("127.0.0.1"), PORTA));
                    s.close();
                } catch (Exception ignorado) {
                }
            }
        }).start();
    }

    /** Envia e espera a resposta (bloqueia; chame fora da thread principal). Devolve null se não responder. */
    static String perguntar(String comando, int esperaMs) {
        try {
            DatagramSocket s = new DatagramSocket();
            s.setSoTimeout(esperaMs);
            byte[] b = comando.getBytes(StandardCharsets.UTF_8);
            s.send(new DatagramPacket(b, b.length, InetAddress.getByName("127.0.0.1"), PORTA));
            byte[] r = new byte[4096];
            DatagramPacket p = new DatagramPacket(r, r.length);
            s.receive(p);
            s.close();
            return new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return null;
        }
    }

    /** De "GET_STATUS PLAYING snes,Nome do Jogo,crc32=1234" tira "Nome do Jogo". */
    static String nomeDoJogo(String status) {
        if (status == null) return null;
        String[] p = status.split(" ", 3);
        if (p.length < 3 || !("PLAYING".equals(p[1]) || "PAUSED".equals(p[1]))) return null;
        String resto = p[2];
        int i = resto.indexOf(',');
        if (i < 0) return null;
        resto = resto.substring(i + 1);
        int c = resto.lastIndexOf(",crc32=");
        if (c >= 0) resto = resto.substring(0, c);
        return resto.isEmpty() ? null : resto;
    }
}
