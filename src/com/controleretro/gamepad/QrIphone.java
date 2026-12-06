package com.controleretro.gamepad;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Desenha o QR do controle para iPhone (com o endereço atual da box) e salva no tema do
 * Pegasus, para a tela "Controle e ajustes" mostrar.
 */
final class QrIphone {
    static final File ARQUIVO = new File("/storage/emulated/0/pegasus-frontend/themes/roda/qr_iphone.png");
    private static String ultimo = "";

    private QrIphone() {
    }

    /** Gera de novo só se o endereço mudou. Chame fora da thread principal. */
    static synchronized void atualizar() {
        String ip = ServidorIphone.enderecoLocal();
        String url = ip == null ? "" : "http://" + ip + ":" + ServidorIphone.PORTA;
        if (url.equals(ultimo) && ARQUIVO.isFile()) return;
        try {
            salvar(desenhar(url));
            ultimo = url;
        } catch (Exception ignorado) {
        }
    }

    private static Bitmap desenhar(String url) {
        int esc = 12, borda = 4, rodape = 70;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (url.isEmpty()) {
            Bitmap b = Bitmap.createBitmap(420, 420, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(Color.WHITE);
            p.setColor(0xFF333333);
            p.setTextSize(30);
            p.setTextAlign(Paint.Align.CENTER);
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
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(26);
        p.setColor(0xFF15171C);
        c.drawText(url.replace("http://", ""), tam / 2f, tam + 30, p);
        return b;
    }

    private static void salvar(Bitmap b) throws Exception {
        File tmp = new File(ARQUIVO.getParentFile(), "qr_iphone.tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.close();
        if (!tmp.renameTo(ARQUIVO)) {
            ARQUIVO.delete();
            tmp.renameTo(ARQUIVO);
        }
    }
}
