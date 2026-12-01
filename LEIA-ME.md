# Escudo Privado 3.1: segurança e privacidade para o Galaxy A56

App Android nativo (Kotlin + Jetpack Compose). Não precisa de root e não tem anúncios. Tudo é
analisado no aparelho. Configurações e registro de eventos ficam **criptografados** (AES-256, chave
no Android Keystore).

## Instalar

1. Copie `APK/EscudoPrivado-3.1.apk` para o celular (ou baixe da página de Releases) e toque nele.
   Permita "instalar desta fonte".
2. **Se você tem a versão 2.0 instalada, desinstale-a antes.** A 3.0 é assinada com a sua chave
   própria, e o Android não aceita trocar a chave por cima.
3. Se o Auto Blocker da Samsung bloquear, desligue-o, instale e religue logo em seguida.

## ⚠ Sua chave de assinatura: FAÇA BACKUP

- `keystore/escudo-release.jks` e `keystore.properties` (com a senha) são a sua chave.
- Sem eles você **não consegue publicar atualizações**: o Android recusa APKs com outra chave.
- Guarde os dois num pendrive ou num gerenciador de senhas. **Nunca** publique esses arquivos (o
  `.gitignore` já os exclui).

## Funções

| Aba | O que faz |
|---|---|
| **Início** | Anel de proteção, ações rápidas (pânico, proteção, VPN), situação, bloqueio do app por biometria, prints bloqueados e atualizações. |
| **Rede** | Validação de VPN, vazamento de IP/DNS, kill switch, filtro de telemetria com DoH, firewall por app, alertas de Wi-Fi e DNS privado. |
| **Segurança** | **Antivírus** (heurística + base de stalkerware da Coalition Against Stalkerware + apps falsos de banco/WhatsApp + teclados espiões; desativar/parar apps; bloquear quem instala apps) · **Integridade** (root, bootloader, Knox, SELinux, depuração por Wi-Fi, certificados de interceptação, APK adulterado, DNS sequestrado) · **Golpes** (antigolpe em notificações, verificador de links, senha vazada) · **Antirroubo** (alerta de intruso, troca de chip, checklist Samsung) · **Admin** (administrador do dispositivo + Shizuku). |
| **Privacidade** | Verificações, relatório de câmera/microfone/GPS em PDF, acessos por app **com remoção dentro do app**, telemetria por app, rastreadores e registro. |
| **Bem-estar** | Tempo de tela, modos Foco e Hora de dormir (com todos os dias da semana), limites e relatório semanal. |

## Modo administrador

- **Administrador do dispositivo** (Segurança > Admin): registra tentativas erradas de desbloqueio
  e trava a tela no pânico.
- **O Android não permite que nenhum app comum remova permissões de outros apps**, nem como
  administrador. Para isso o Escudo usa o **Shizuku**, que dá os mesmos poderes de um comando ADB
  sem root e sem computador:
  1. Instale o Shizuku pela Play Store.
  2. Ative as Opções do desenvolvedor e ligue a **Depuração por Wi-Fi**.
  3. No Shizuku, toque em "Parear" (via notificação) e depois em "Iniciar".
  4. No Escudo, vá em Segurança > Admin > "Autorizar o Escudo".
  5. **Desligue a depuração por Wi-Fi** ao terminar. O Shizuku continua ativo até você reiniciar
     o celular; depois disso, repita o passo 3.

  Com isso você pode remover permissões (Privacidade > Acessos > toque no app), desativar ou
  parar apps suspeitos, bloquear quem instala apps e ativar o DNS privado com um toque.

## Atualização automática pelo GitHub

Repositório: https://github.com/karimynasser/escudo-privado (já vem configurado no app).

1. Para cada nova versão, aumente `versionCode` e `versionName` em `app/build.gradle.kts`, rode
   `gradlew assembleRelease` e crie uma **Release** com a tag `vX.Y` anexando o APK de
   `app/build/outputs/apk/release/`.
2. O app verifica uma vez por dia. Em Início > Atualizações, "Baixar e instalar" baixa o APK e,
   **antes de instalar**, confere o hash publicado pelo GitHub, se a assinatura é a sua chave e se a
   versão é mais nova. Se algo não bater, o arquivo é apagado.
3. A cada push, o GitHub Actions compila e roda os testes (sem a chave). O Dependabot avisa sobre
   bibliotecas com correções de segurança.

## Recompilar

`gradlew assembleRelease` gera o APK assinado com a sua chave e reduzido pelo R8.
`gradlew testDebugUnitTest` roda os testes automáticos.

## Limitações honestas (Android sem root)

- Só uma VPN pode ficar ativa por vez. O app **não toma mais o lugar da sua VPN ao ser aberto**
  (bug corrigido na 3.0).
- O antivírus é heurístico, e a base de stalkerware cobre apps espiões **conhecidos**.
- O antigolpe vê só o texto que aparece nas notificações; mensagens com prévia oculta não são analisadas.
- A câmera não é usada para fotografar intrusos: o Android 11+ não permite isso em segundo plano.
- O Shizuku precisa ser iniciado de novo depois de cada reinicialização do celular.
