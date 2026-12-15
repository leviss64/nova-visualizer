# Nova Visualizer

Monitor de temperaturas e gerenciador de arquivos para o seu **Xbox 360** (RGH/JTAG ou Bad Update) rodando **Aurora + NOVA** — em Android nativo, sem WebView.

O Novo Visualizer conversa com o console na sua rede local: lê as temperaturas e o jogo em execução pela API do NOVA e gerencia os arquivos do console pelo FTP do Aurora. Tudo sem nuvem, sem conta e sem servidor intermediário.

## Recursos

**Monitoramento**
- Temperaturas de CPU, GPU, memória e carcaça em tempo real, com alvo e máximo do SMC quando disponíveis.
- Jogo em execução, memória RAM e gráfico do histórico das últimas 2 horas.
- Ranking dos jogos que mais esquentam, com base nas sessões registradas.
- Notificação permanente com as temperaturas e alerta crítico perto do limite.

**Arquivos e backup**
- Navegação completa pelo FTP do Aurora: baixar, enviar, renomear, apagar, criar pasta e copiar/mover.
- Backup dos perfis do Xbox 360 com manifesto SHA-256 e restauração verificada arquivo a arquivo.
- Pull-to-refresh, fila de transferência com progresso e cancelamento.

**Modo Cockpit**
- Transforma um celular antigo num painel de desempenho: layout horizontal, tela sempre acesa e visão completa de temperaturas, gráfico, jogo, RAM e conexão.

**Interface**
- Material 3 Expressive: molas, formas que se transformam e dock flutuante.
- Tema claro/escuro, paleta espacial (azul/violeta), Material You e AMOLED preto puro.
- Níveis de animação (completas, médias, rápidas ou desligadas).
- Português, inglês e espanhol.

**Atualizações**
- O app verifica as releases deste repositório, baixa o APK e abre o instalador do Android.

## Capturas de tela

| Painel | Modo Cockpit | Arquivos |
| --- | --- | --- |
| ![Painel](docs/screenshots/Home.png) | ![Modo Cockpit](docs/screenshots/Cockpit-mode.png) | ![Arquivos](docs/screenshots/Files.png) |

| Backup | Ajustes |
| --- | --- |
| ![Backup](docs/screenshots/Backup.png) | ![Ajustes](docs/screenshots/Settings.png) |

## Requisitos

- Xbox 360 destravado (RGH/JTAG ou Bad Update) com **Aurora + NOVA** ativos. O NOVA já vem com o Aurora desde a 0.7b.
- Celular Android 8.0+ na mesma rede Wi-Fi do console.
- Usuário/senha do FTP do Aurora (padrão `xboxftp` / `xboxftp`) e do NOVA (padrão `xboxhttp` / `xboxhttp`).

## Instalação

Baixe o APK mais recente na aba **[Releases](../../releases)** e instale no celular. Na primeira abertura, informe o IP do console (ou `auto` para descobrir na rede) e as credenciais.

## Compilando

Requisitos: **JDK 21**, Android SDK com `compileSdk 37` e Gradle 9.7 (o wrapper já está no repositório).

```bash
./gradlew :app:assembleDebug     # APK de debug
./gradlew :app:assembleRelease   # APK de release (R8 + recursos reduzidos)
```

Para assinar o release com sua própria chave, crie um `keystore.properties` na raiz (ignorado pelo git) com `storeFile`, `storePassword`, `keyAlias` e `keyPassword`. Sem ele, o build usa a chave de debug padrão do Android.

## Estrutura

```
app/src/main/java/com/novamonitor/
├── MainActivity.kt              # Activity única (Compose, edge-to-edge)
├── data/                        # HTTP do NOVA, FTP, histórico, storage, updater, prefs
├── model/                       # estado tipado do monitoramento
├── service/                     # polling em foreground + notificações
├── session/                     # sessão FTP: arquivos, backup, restauração
└── ui/                          # tema, telas, componentes e onboarding
```

## Privacidade

O app só se comunica com o console na sua rede local (HTTP do NOVA e FTP do Aurora) e com o GitHub para checar atualizações. Temperaturas, histórico, backups e credenciais ficam no seu aparelho; não há analytics, contas nem servidores próprios.

## Licença

[GPL-3.0](LICENSE) — software livre para usar, estudar, compartilhar e modificar, mantendo as obras derivadas abertas.

## Créditos

- Ícones: Material Symbols Rounded (Apache 2.0).
- Inspiração de design: [Orion Store](https://github.com/RookieEnough/Orion-Store).
- Aurora, NOVA e Xbox 360 são projetos/marcas de seus respectivos donos; este app é um cliente independente feito pela comunidade.
