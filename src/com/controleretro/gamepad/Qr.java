package com.controleretro.gamepad;

import java.nio.charset.StandardCharsets;

/**
 * Gerador de QR code mínimo (modo byte, versões 1 a 4, até 78 bytes).
 * Suficiente para um endereço como http://192.168.0.10:8080. Java puro, sem Android.
 */
final class Qr {
    // Versões 1-3 com correção M; versão 4 com correção L (um bloco só, até 78 bytes).
    private static final int[] DADOS = {0, 16, 28, 44, 80};    // palavras de dados por versão
    private static final int[] CORRECAO = {0, 10, 16, 26, 20}; // palavras de correção por versão
    private static final int[] NIVEL = {0, 0, 0, 0, 1};        // bits do nível: M = 00, L = 01
    private static final int[] ALINHAMENTO = {0, 0, 18, 22, 26};
    private static final int MAIOR = 4;

    private Qr() {
    }

    /** Matriz [linha][coluna], true = escuro. */
    static boolean[][] matriz(String texto) {
        byte[] b = texto.getBytes(StandardCharsets.UTF_8);
        int v = 1;
        while (v <= MAIOR && b.length + 2 > DADOS[v]) v++;
        if (v > MAIOR) throw new IllegalArgumentException("texto grande demais para o QR");
        int tam = 17 + 4 * v;

        // Fluxo de bits: modo byte (0100), tamanho (8 bits), dados, terminador, enchimento
        int cap = DADOS[v] * 8;
        boolean[] bits = new boolean[cap];
        int n = 0;
        n = por(bits, n, 0x4, 4);
        n = por(bits, n, b.length, 8);
        for (byte x : b) n = por(bits, n, x & 0xFF, 8);
        n = Math.min(cap, n + 4);
        n = (n + 7) / 8 * 8;
        int[] palavras = new int[DADOS[v]];
        for (int i = 0; i < n / 8; i++) {
            int w = 0;
            for (int j = 0; j < 8; j++) w = (w << 1) | (bits[i * 8 + j] ? 1 : 0);
            palavras[i] = w;
        }
        for (int i = n / 8, k = 0; i < palavras.length; i++, k++) palavras[i] = (k % 2 == 0) ? 0xEC : 0x11;

        int[] ecc = resto(palavras, divisor(CORRECAO[v]));
        int[] tudo = new int[palavras.length + ecc.length];
        System.arraycopy(palavras, 0, tudo, 0, palavras.length);
        System.arraycopy(ecc, 0, tudo, palavras.length, ecc.length);

        boolean[][] m = new boolean[tam][tam];
        boolean[][] fixo = new boolean[tam][tam];
        // Padrões fixos
        for (int i = 0; i < tam; i++) {
            marcar(m, fixo, 6, i, i % 2 == 0);
            marcar(m, fixo, i, 6, i % 2 == 0);
        }
        localizador(m, fixo, 3, 3);
        localizador(m, fixo, tam - 4, 3);
        localizador(m, fixo, 3, tam - 4);
        if (ALINHAMENTO[v] > 0) {
            int c = ALINHAMENTO[v];
            for (int dy = -2; dy <= 2; dy++)
                for (int dx = -2; dx <= 2; dx++)
                    marcar(m, fixo, c + dx, c + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
        }
        formato(m, fixo, NIVEL[v], 0); // reserva as posições

        // Dados em zigue-zague
        int i = 0;
        for (int dir = tam - 1; dir >= 1; dir -= 2) {
            if (dir == 6) dir = 5;
            for (int vert = 0; vert < tam; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = dir - j;
                    boolean subindo = ((dir + 1) & 2) == 0;
                    int y = subindo ? tam - 1 - vert : vert;
                    if (!fixo[y][x] && i < tudo.length * 8) {
                        m[y][x] = ((tudo[i >>> 3] >>> (7 - (i & 7))) & 1) != 0;
                        i++;
                    }
                }
            }
        }
        // Máscara 0: (x + y) par
        for (int y = 0; y < tam; y++)
            for (int x = 0; x < tam; x++)
                if (!fixo[y][x] && (x + y) % 2 == 0) m[y][x] = !m[y][x];
        formato(m, fixo, NIVEL[v], 0);
        return m;
    }

    private static int por(boolean[] bits, int n, int valor, int qtd) {
        for (int i = qtd - 1; i >= 0; i--) bits[n++] = ((valor >>> i) & 1) != 0;
        return n;
    }

    private static void marcar(boolean[][] m, boolean[][] fixo, int x, int y, boolean escuro) {
        m[y][x] = escuro;
        fixo[y][x] = true;
    }

    private static void localizador(boolean[][] m, boolean[][] fixo, int cx, int cy) {
        int tam = m.length;
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx, y = cy + dy;
                if (x < 0 || y < 0 || x >= tam || y >= tam) continue;
                int d = Math.max(Math.abs(dx), Math.abs(dy));
                marcar(m, fixo, x, y, d != 2 && d != 4);
            }
    }

    /** Informação de formato: nível (M = 00, L = 01) + máscara. */
    private static void formato(boolean[][] m, boolean[][] fixo, int nivel, int mascara) {
        int dados = (nivel << 3) | mascara;
        int r = dados;
        for (int i = 0; i < 10; i++) r = (r << 1) ^ ((r >>> 9) * 0x537);
        int bits = ((dados << 10) | r) ^ 0x5412;
        int tam = m.length;
        for (int i = 0; i <= 5; i++) marcar(m, fixo, 8, i, bit(bits, i));
        marcar(m, fixo, 8, 7, bit(bits, 6));
        marcar(m, fixo, 8, 8, bit(bits, 7));
        marcar(m, fixo, 7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) marcar(m, fixo, 14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) marcar(m, fixo, tam - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) marcar(m, fixo, 8, tam - 15 + i, bit(bits, i));
        marcar(m, fixo, 8, tam - 8, true); // módulo escuro fixo
    }

    private static boolean bit(int x, int i) {
        return ((x >>> i) & 1) != 0;
    }

    // ---------- Reed-Solomon em GF(256) ----------

    private static int vezes(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }

    private static int[] divisor(int grau) {
        int[] r = new int[grau];
        r[grau - 1] = 1;
        int raiz = 1;
        for (int i = 0; i < grau; i++) {
            for (int j = 0; j < r.length; j++) {
                r[j] = vezes(r[j], raiz);
                if (j + 1 < r.length) r[j] ^= r[j + 1];
            }
            raiz = vezes(raiz, 0x02);
        }
        return r;
    }

    private static int[] resto(int[] dados, int[] div) {
        int[] res = new int[div.length];
        for (int b : dados) {
            int fator = b ^ res[0];
            System.arraycopy(res, 1, res, 0, res.length - 1);
            res[res.length - 1] = 0;
            for (int i = 0; i < res.length; i++) res[i] ^= vezes(div[i], fator);
        }
        return res;
    }
}
