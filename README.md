# Controle Retro

App Android grátis que transforma o celular num **controle remoto Bluetooth da TV box**. Não precisa de Wi-Fi: o celular aparece para a box como um controle comum.

- Direcional redondo com OK, Voltar, Início, Menu do jogo, Select, Start (▶❚❚), volume e mudo
- Acha e conecta sozinho na TV box, e reconecta se a conexão cair
- Vibra ao tocar; segurar o volume repete
- **Teclado**: escreve no teclado do celular e o texto é digitado na TV (acentos viram letra simples)

Início, volume e mudo saem como botões de controle que nenhum jogo usa (C, Z, THUMBL, THUMBR); o app da TV box os traduz.

## Dois apps

- **ControleRetro.apk** (celular): só o controle. Pede apenas Bluetooth, então o Play Protect deixa instalar.
- **ControleRetroBox.apk** (TV box): deixa a box visível (`Visivel`), esquece celulares pareados (`Esquecer`), mostra a mini janela do jogo (Continuar / Salvar / Carregar / Sair) quando o botão MENU é apertado no RetroArch, e faz Início, volume e mudo funcionarem. Usa um serviço de acessibilidade, por isso fica separado do app do celular.

## Controle pelo navegador (qualquer celular, sem instalar)

O app da TV box também serve uma página de controle na rede da casa (porta 8080). A TV mostra um QR e um código de 4 dígitos. O QR leva ao nome `controle.local` (a box responde por mDNS), então o endereço numérico não aparece no QR nem na barra do navegador; ao tocar, a página entra em tela cheia. O código muda quando a TV box reinicia, e o servidor só aceita celulares da rede local que mandaram o código certo (depois de 8 erros seguidos, trava por 1 minuto).

- **Na roda e nos apps:** vira controle remoto (setas, OK, voltar, início, volume, mudo, teclado). As teclas são apertadas de verdade pelo ADB da própria box (`sendevent` no receptor do controle remoto), porque um app comum não pode simular teclas.
- **No jogo:** vira o controle do Jogador 1 a 4, pelo "network remote" do RetroArch (UDP 55400 + jogador − 1). A página troca sozinha entre os dois modos.

No `retroarch.cfg`: `network_remote_enable = "true"`, `network_remote_base_port = "55400"` e `network_remote_enable_user_p1..p4 = "true"`. A box precisa do ADB por rede ligado na porta 5555.

## Como usar

1. No celular, baixe [ControleRetro.apk](https://github.com/kamikaze323/controle-retro/raw/main/apk/ControleRetro.apk) e instale (permita "instalar apps desconhecidos"). Na TV box vai o [ControleRetroBox.apk](https://github.com/kamikaze323/controle-retro/raw/main/apk/ControleRetroBox.apk).
2. Na TV box, deixe o Bluetooth visível. Se a box tiver o app instalado, abra `Visivel`:
   `am start -n com.controleretro.box/com.controleretro.gamepad.Visivel`
3. No celular, abra o app, e ele conecta sozinho na box (ou toque em **Conectar** e escolha a box). Confirme na TV se pedir.

Precisa de Android 9 ou mais novo, com suporte ao perfil Bluetooth HID Device (a maioria dos celulares). iPhone não permite isso.

## Botões enviados

| Toque | Botão do controle |
|---|---|
| OK / Voltar | BUTTON_A + Enter / BUTTON_B + Esc |
| Select / Start / Menu do jogo | SELECT / START / MODE |
| Início (launcher da TV box) / Mudo | THUMBL / THUMBR |
| Teclado | relatório de teclado (ID 2), teclado americano |
| Volume + / − | BUTTON_C / BUTTON_Z |
| Direcional | hat (D-pad) |

## Compilar

Precisa do JDK 17 e do Android SDK (build-tools 34, platform 34). Sem Gradle:

```
bash build.sh
```

Os APKs saem em `build/ControleRetro.apk` (celular) e `build/ControleRetroBox.apk` (TV box). A chave de assinatura fica em `assinatura/` (fora do git). Guarde-a: atualizações precisam da mesma chave.

Licença MIT.
