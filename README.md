# Escudo Privado

[![CI](https://github.com/karimynasser/escudo-privado/actions/workflows/ci.yml/badge.svg)](https://github.com/karimynasser/escudo-privado/actions/workflows/ci.yml)
[![Versão](https://img.shields.io/github/v/release/karimynasser/escudo-privado?label=vers%C3%A3o)](https://github.com/karimynasser/escudo-privado/releases/latest)
[![Licença: GPL v3](https://img.shields.io/badge/licen%C3%A7a-GPLv3-blue.svg)](LICENSE)

App Android de **privacidade e segurança** feito para o Samsung Galaxy A56, mas compatível com qualquer
Android 12 ou mais novo. Não precisa de root, não tem anúncios e **não envia nenhum dado para servidores**.
Tudo é analisado no próprio aparelho, e as configurações e o registro de eventos ficam criptografados
(AES-256, chave no Android Keystore).

## Instalar

1. No celular, abra a [última versão](https://github.com/karimynasser/escudo-privado/releases/latest)
   e baixe o arquivo `EscudoPrivado-x.y.apk`.
2. Abra o arquivo e permita "instalar apps desconhecidos" para o navegador ou o gerenciador de arquivos.
3. Se o **Auto Blocker** da Samsung bloquear a instalação, desligue-o, instale e religue logo em seguida.
4. Siga o assistente de configuração (cerca de 2 minutos).

**Confira a assinatura.** Todo APK oficial é assinado com o mesmo certificado:

```
SHA-256: 6e:ca:17:3b:59:d7:5a:88:ef:c3:27:ce:45:93:3d:dd:fd:ae:0d:50:b8:5e:fc:17:d3:da:94:fe:7b:1b:f9:26
```

### Atualizações

O app verifica este repositório uma vez por dia. Quando há versão nova, ele baixa o APK e **só instala
se tudo bater**: o hash do arquivo é o mesmo publicado pelo GitHub, o certificado é o mesmo do app
instalado e a versão é mais nova. Se qualquer verificação falhar, nada é instalado.

Também dá para acompanhar as versões pelo [Obtainium](https://github.com/ImranR98/Obtainium): adicione
o endereço `https://github.com/karimynasser/escudo-privado`.

## Funções

| Aba | O que faz |
|---|---|
| **Início** | Nota de proteção, botão de pânico (corta a internet e trava a tela), bloqueio do app por biometria, backup criptografado das configurações e atualizações. |
| **Rede** | Valida a VPN (IP, vazamento de DNS), kill switch, filtro de telemetria com DNS criptografado (DoH), firewall por app, consumo de internet por app (incluindo uso em segundo plano), alerta de Wi-Fi inseguro e DNS privado. |
| **Segurança** | Antivírus heurístico com base de stalkerware, apps falsos de banco/WhatsApp e teclados espiões. Integridade (root, bootloader, depuração, certificados de interceptação, DNS sequestrado). Antigolpe em notificações, verificador de links e checagem de senha vazada. Antirroubo (alerta de intruso, troca de chip). Modo administrador com Shizuku. |
| **Segurança > Banco seguro** | Ao abrir um app de banco, confere acessibilidade, sobreposição, espelhamento e acesso remoto. Alerta em tela cheia no golpe da falsa central (ligação + banco/instalador/AnyDesk/compartilhamento de tela). Leitor de QR e Pix que mostra o recebedor e detecta código adulterado. Vigia de acessibilidade, administradores, MDM e certificados. |
| **Segurança > Coação e roubo** | Senha de coação (abre normal, corta a internet em silêncio e trava a tela), modo viagem (suspende bancos e esconde notificações), bloqueio automático (chip removido, relógio/fone desconectado, erros de desbloqueio) e detector de rastreadores (AirTag, SmartTag, Tile). |
| **Segurança > Ferramentas** | Alerta de rede 2G, limpeza de Wi-Fi abertos salvos, gerador e verificador de senhas, apps abandonados e patch do Android, relatório mensal em PDF e registro à prova de adulteração. |
| **Privacidade** | Relatório de câmera, microfone e GPS (em PDF), permissões por app **com remoção dentro do app**, rastreadores e telemetria por app. |
| **Bem-estar** | Tempo de tela, modos Foco e Hora de dormir, limites diários e relatório semanal. |

Só a parte antigolpe, num app mais leve e sem VPN: [Anti-Golpe Brasil](https://github.com/karimynasser/anti-golpe-brasil).

## Modo administrador (Shizuku)

O Android não deixa nenhum app comum mexer nas permissões de outros apps, nem como administrador do
dispositivo. Com o [Shizuku](https://shizuku.rikka.app/) (gratuito, sem root), o Escudo consegue remover
permissões, desativar apps suspeitos e configurar o DNS privado sem você sair do app. O assistente e a
aba **Segurança > Admin** explicam o passo a passo.

## Privacidade

- Sem telemetria, sem anúncios, sem contas.
- As conexões feitas pelo app são só estas: verificar o IP e o DNS (teste de VPN), baixar listas
  públicas de bloqueio e ameaças, a checagem de senha vazada (por *k-anonimato*: só os 5 primeiros
  caracteres do hash saem do aparelho) e procurar atualizações neste repositório.

## Limitações (Android sem root)

- Só uma VPN pode ficar ativa por vez. O filtro local de telemetria não funciona junto com uma VPN
  comercial; nesse caso use o DNS privado.
- O antivírus é heurístico e a base de stalkerware cobre apps espiões **conhecidos**.
- O antigolpe só vê o texto que aparece nas notificações.
- O Shizuku precisa ser iniciado de novo depois de reiniciar o celular.

## Compilar

Requisitos: JDK 17 e Android SDK 35.

```
./gradlew testDebugUnitTest   # testes
./gradlew assembleDebug       # APK de desenvolvimento
```

O APK de release é assinado com uma chave que **não está neste repositório**. Sem ela, o build usa a
chave de depuração.

## Licença

[GNU GPL v3](LICENSE). Você pode usar, estudar, modificar e redistribuir; versões modificadas devem
continuar com o código aberto sob a mesma licença.
