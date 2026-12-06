package com.controleretro.gamepad;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Desenha o QR do controle pelo navegador e salva no tema do Pegasus. Embaixo do QR vai só
 * o código de acesso (o endereço da box não aparece escrito na TV).
 */
final class QrNavegador {
    static final File ARQUIVO = new File("/storage/emulated/0/pegasus-frontend/themes/roda/qr_navegador.png");
    /** Arquivo opcional com o nome da box na internet (uma linha). */
    static final File NOME_TXT = new File("/storage/emulated/0/controle-retro/nome.txt");
    private static String ultimo = "";

    private QrNavegador() {
    }

    /** Gera de novo só se o endereço ou o código mudou. Chame fora da thread principal. */
    static synchronized void atualizar(String codigo) {
        String ip = ServidorNavegador.enderecoLocal();
        // Se houver um nome configurado (ex.: DuckDNS) que aponta para esta box, o QR leva o
        // nome; senão leva o endereço numérico, que sempre funciona na rede de casa.
        String host = ip;
        String nome = nomeConfigurado();
        if (ip != null && nome != null && apontaPara(nome, ip)) host = nome;
        String url = ip == null ? "" : "http://" + host + ":" + ServidorNavegador.PORTA + "/?c=" + codigo;
        if (url.equals(ultimo) && ARQUIVO.isFile()) return;
        try {
            salvar(desenhar(url, codigo));
            ultimo = url;
        } catch (Exception ignorado) {
        }
    }

    /** Lê o nome de NOME_TXT ("fulano" vira "fulano.duckdns.org"). */
    static String nomeConfigurado() {
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(NOME_TXT));
            String linha = r.readLine();
            r.close();
            if (linha == null) return null;
            linha = linha.trim().toLowerCase(java.util.Locale.ROOT);
            if (!linha.matches("[a-z0-9.-]{1,60}")) return null;
            return linha.contains(".") ? linha : linha + ".duckdns.org";
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean apontaPara(String nome, String ip) {
        try {
            for (java.net.InetAddress a : java.net.InetAddress.getAllByName(nome))
                if (ip.equals(a.getHostAddress())) return true;
        } catch (Exception ignorado) {
        }
        return false;
    }

    private static Bitmap desenhar(String url, String codigo) {
        int esc = 12, borda = 4, rodape = 92;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(Paint.Align.CENTER);
        if (url.isEmpty()) {
            Bitmap b = Bitmap.createBitmap(420, 420, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(Color.WHITE);
            p.setColor(0xFF333333);
            p.setTextSize(30);
            c.drawText("Box sem Wi-Fi", 210, 200, p);
            p.setTextSize(22);
            c.drawText("Conecte a box a uma rede", 210, 240, p);
            return b;
        }
        boolean[][] m = Qr.matriz(url);
        int tam = (m.length + 2 * borda) * esc;
        Bitmap b = Bitmap.createBitmap(tam, tam + rodape, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Color.WHITE);
        p.setColor(Color.BLACK);
        for (int y = 0; y < m.length; y++)
            for (int x = 0; x < m.length; x++)
                if (m[y][x])
                    c.drawRect((x + borda) * esc, (y + borda) * esc, (x + borda + 1) * esc, (y + borda + 1) * esc, p);
        p.setColor(0xFF5B6170);
        p.setTextSize(24);
        c.drawText("código", tam / 2f, tam + 8, p);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextSize(60);
        p.setColor(0xFF15171C);
        StringBuilder espacado = new StringBuilder();
        for (int i = 0; i < codigo.length(); i++) espacado.append(i > 0 ? " " : "").append(codigo.charAt(i));
        c.drawText(espacado.toString(), tam / 2f, tam + 68, p);
        return b;
    }

    private static void salvar(Bitmap b) throws Exception {
        File tmp = new File(ARQUIVO.getParentFile(), "qr_navegador.tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.close();
        if (!tmp.renameTo(ARQUIVO)) {
            ARQUIVO.delete();
            tmp.renameTo(ARQUIVO);
        }
    }
}
