# Controle Retro

App Android grátis que transforma o celular num **controle Bluetooth** (gamepad) para TV box, Android TV ou PC. Não precisa de Wi-Fi nem de app instalado do outro lado: o celular aparece como um controle comum.

- Direcional, A, B, X, Y, L, R, L2, R2, Select, Start e Menu
- Vários dedos ao mesmo tempo, vibração ao tocar
- Lembra a última TV box e reconecta sozinho

## Dois apps

- **ControleRetro.apk** (celular): só o controle. Pede apenas Bluetooth, então o Play Protect deixa instalar.
- **ControleRetroBox.apk** (TV box): deixa a box visível (`Visivel`), esquece celulares pareados (`Esquecer`) e mostra a mini janela do jogo (Continuar / Salvar / Carregar / Sair) quando o botão MENU é apertado no RetroArch. Usa um serviço de acessibilidade, por isso fica separado do app do celular.

## Como usar

1. No celular, baixe [ControleRetro.apk](https://github.com/kamikaze323/controle-retro/raw/main/apk/ControleRetro.apk) e instale (permita "instalar apps desconhecidos"). Na TV box vai o [ControleRetroBox.apk](https://github.com/kamikaze323/controle-retro/raw/main/apk/ControleRetroBox.apk).
2. Na TV box, deixe o Bluetooth visível. Se a box tiver o app instalado, abra `Visivel`:
   `am start -n com.controleretro.box/com.controleretro.gamepad.Visivel`
3. No celular, abra o app, toque em **Conectar à TV box** e escolha a box. Confirme na TV se pedir.

Precisa de Android 9 ou mais novo, com suporte ao perfil Bluetooth HID Device (a maioria dos celulares). iPhone não permite isso.

## iPhone (pelo navegador, só para jogar)

O app da TV box também serve uma página de controle em `http://<ip-da-box>:8080` (sem internet, só a rede local). O iPhone entra no mesmo Wi-Fi, lê o QR que a box gera (`qr_iphone.png` no tema) e o controle abre no Safari. Ele escolhe Jogador 2, 3 ou 4 e os botões vão direto para o RetroArch pelo "network remote" (UDP 55400 + jogador − 1). O Jogador 1 e a navegação da roda ficam com o controle remoto ou com um Android.

No `retroarch.cfg`: `network_remote_enable = "true"`, `network_remote_base_port = "55400"` e `network_remote_enable_user_p2/p3/p4 = "true"`.

## Botões enviados

| Toque | Botão do controle |
|---|---|
| A / B / X / Y | BUTTON_A / B / X / Y |
| L / R / L2 / R2 | L1 / R1 / L2 / R2 |
| Select / Start / Menu | SELECT / START / MODE |
| Direcional | hat (D-pad) |

## Compilar

Precisa do JDK 17 e do Android SDK (build-tools 34, platform 34). Sem Gradle:

```
bash build.sh
```

Os APKs saem em `build/ControleRetro.apk` (celular) e `build/ControleRetroBox.apk` (TV box). A chave de assinatura fica em `assinatura/` (fora do git). Guarde-a: atualizações precisam da mesma chave.

Licença MIT.
