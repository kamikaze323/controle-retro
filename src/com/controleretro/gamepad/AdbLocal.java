package com.controleretro.gamepad;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;

/**
 * Fala com o ADB da própria TV box (127.0.0.1:5555) para apertar teclas de verdade.
 * Apps comuns não podem simular teclas; o shell do ADB pode (sendevent no receptor do
 * controle remoto). A box precisa autorizar a chave deste app uma vez.
 */
final class AdbLocal {
    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
            OKAY = 0x59414b4f, CLSE = 0x45534c43, WRTE = 0x45545257;
    private static final int VERSAO = 0x01000000, MAX = 4096;
    private static final int TOKEN = 1, ASSINATURA = 2, CHAVE_PUBLICA = 3;
    /** Prefixo DigestInfo do SHA-1: o adbd confere a assinatura como RSA/SHA-1 sobre o token. */
    private static final byte[] SHA1_INFO = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    private final Context ctx;
    private KeyPair chaves;
    private Socket s;
    private DataInputStream in;
    private OutputStream out;
    private int local = 1, remoto;
    private final Object okay = new Object();
    private boolean podeEscrever;
    private volatile boolean pronto;

    AdbLocal(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    // ---------- Chave ----------

    private synchronized KeyPair chaves() throws Exception {
        if (chaves != null) return chaves;
        SharedPreferences p = ctx.getSharedPreferences("adb", Context.MODE_PRIVATE);
        KeyFactory kf = KeyFactory.getInstance("RSA");
        String pub = p.getString("pub", null), priv = p.getString("priv", null);
        if (pub != null && priv != null) {
            chaves = new KeyPair(
                    kf.generatePublic(new X509EncodedKeySpec(Base64.decode(pub, Base64.DEFAULT))),
                    kf.generatePrivate(new PKCS8EncodedKeySpec(Base64.decode(priv, Base64.DEFAULT))));
        } else {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            chaves = g.generateKeyPair();
            p.edit().putString("pub", Base64.encodeToString(chaves.getPublic().getEncoded(), Base64.NO_WRAP))
                    .putString("priv", Base64.encodeToString(chaves.getPrivate().getEncoded(), Base64.NO_WRAP))
                    .apply();
        }
        salvarChavePublica();
        return chaves;
    }

    /** A chave no formato do adb_keys (para autorizar sem precisar do aviso na TV). */
    String chavePublicaAdb() throws Exception {
        RSAPublicKey k = (RSAPublicKey) chaves().getPublic();
        BigInteger n = k.getModulus();
        int palavras = 2048 / 32;
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = n.mod(r32).modInverse(r32).negate().mod(r32);
        BigInteger rr = BigInteger.ONE.shiftLeft(4096).mod(n);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(palavras).putInt(n0inv.intValue());
        b.put(pequenoPrimeiro(n, 256)).put(pequenoPrimeiro(rr, 256));
        b.putInt(k.getPublicExponent().intValue());
        return Base64.encodeToString(b.array(), Base64.NO_WRAP) + " controle-retro@tvbox";
    }

    private static byte[] pequenoPrimeiro(BigInteger v, int tam) {
        byte[] grande = v.toByteArray(), r = new byte[tam];
        for (int i = 0; i < tam && i < grande.length; i++) r[i] = grande[grande.length - 1 - i];
        return r;
    }

    private void salvarChavePublica() {
        try {
            File pasta = ctx.getExternalFilesDir(null);
            if (pasta == null) return;
            FileOutputStream f = new FileOutputStream(new File(pasta, "adbkey.pub"));
            f.write((chavePublicaAdb() + "\n").getBytes(StandardCharsets.UTF_8));
            f.close();
        } catch (Exception ignorado) {
        }
    }

    private byte[] assinar(byte[] token) throws Exception {
        PrivateKey k = chaves().getPrivate();
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, k);
        c.update(SHA1_INFO);
        return c.doFinal(token);
    }

    // ---------- Protocolo ----------

    private void mandar(int cmd, int a0, int a1, byte[] dados) throws IOException {
        if (dados == null) dados = new byte[0];
        int soma = 0;
        for (byte x : dados) soma += x & 0xFF;
        ByteBuffer b = ByteBuffer.allocate(24 + dados.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(dados.length).putInt(soma).putInt(~cmd).put(dados);
        synchronized (this) {
            out.write(b.array());
            out.flush();
        }
    }

    private int[] cab = new int[6];

    private byte[] receber() throws IOException {
        byte[] c = new byte[24];
        in.readFully(c);
        ByteBuffer b = ByteBuffer.wrap(c).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 6; i++) cab[i] = b.getInt();
        byte[] dados = new byte[cab[3]];
        in.readFully(dados);
        return dados;
    }

    /** Conecta, autentica e abre um shell. Devolve false se a box ainda não autorizou. */
    private synchronized boolean abrir() {
        if (pronto) return true;
        fechar();
        try {
            s = new Socket();
            s.connect(new InetSocketAddress("127.0.0.1", 5555), 2000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(0);
            in = new DataInputStream(s.getInputStream());
            out = s.getOutputStream();
            mandar(CNXN, VERSAO, MAX, "host::\0".getBytes(StandardCharsets.UTF_8));
            boolean assinei = false;
            s.setSoTimeout(8000);
            while (true) {
                byte[] d = receber();
                if (cab[0] == CNXN) break;
                if (cab[0] != AUTH || cab[1] != TOKEN) throw new IOException("resposta estranha");
                if (!assinei) {
                    mandar(AUTH, ASSINATURA, 0, assinar(d));
                    assinei = true;
                } else {
                    // Chave desconhecida: manda a pública (a TV mostra "Permitir depuração?").
                    mandar(AUTH, CHAVE_PUBLICA, 0, (chavePublicaAdb() + "\0").getBytes(StandardCharsets.UTF_8));
                    s.setSoTimeout(60000);
                }
            }
            local++;
            mandar(OPEN, local, 0, "shell:\0".getBytes(StandardCharsets.UTF_8));
            while (true) {
                receber();
                if (cab[0] == OKAY && cab[2] == local) {
                    remoto = cab[1];
                    break;
                }
                if (cab[0] == CLSE) throw new IOException("shell recusado");
            }
            s.setSoTimeout(0);
            podeEscrever = true;
            pronto = true;
            new Thread(new Runnable() {
                public void run() {
                    ler();
                }
            }, "adb-local").start();
            return true;
        } catch (Exception e) {
            fechar();
            return false;
        }
    }

    /** Lê o que o shell devolve (e libera a próxima escrita). */
    private void ler() {
        try {
            while (pronto) {
                receber();
                if (cab[0] == OKAY) {
                    synchronized (okay) {
                        podeEscrever = true;
                        okay.notifyAll();
                    }
                } else if (cab[0] == WRTE) {
                    mandar(OKAY, local, remoto, null);
                } else if (cab[0] == CLSE) {
                    break;
                }
            }
        } catch (IOException ignorado) {
        }
        fechar();
    }

    private synchronized void fechar() {
        pronto = false;
        synchronized (okay) {
            podeEscrever = false;
            okay.notifyAll();
        }
        try {
            if (s != null) s.close();
        } catch (IOException ignorado) {
        }
        s = null;
    }

    /** Roda um comando no shell da box (sem esperar o fim). */
    boolean comando(String linha) {
        for (int tentativa = 0; tentativa < 2; tentativa++) {
            if (!abrir()) return false;
            try {
                synchronized (okay) {
                    long limite = System.currentTimeMillis() + 2000;
                    while (!podeEscrever && pronto) {
                        long falta = limite - System.currentTimeMillis();
                        if (falta <= 0) throw new IOException("sem resposta");
                        okay.wait(falta);
                    }
                    if (!pronto) continue;
                    podeEscrever = false;
                }
                mandar(WRTE, local, remoto, (linha + "\n").getBytes(StandardCharsets.UTF_8));
                return true;
            } catch (Exception e) {
                fechar();
            }
        }
        return false;
    }

    boolean pronto() {
        return abrir();
    }
}
