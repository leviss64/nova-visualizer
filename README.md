# Nova Visualizer

Monitor de temperaturas e gerenciador de arquivos para o seu **Xbox 360** (RGH/JTAG ou Bad Update) rodando **Aurora + NOVA** — em Android nativo, sem WebView.

O Nova Visualizer conversa com o console na sua rede local: lê as temperaturas e o jogo em execução pela API do NOVA (ou pelo `tempbcast` do DashLaunch) e gerencia os arquivos do console pelo FTP do Aurora. Tudo sem nuvem, sem conta e sem servidor intermediário.

## Recursos

**Monitoramento**
- Temperaturas de CPU, GPU, memória e carcaça em tempo real, com alvo e máximo do SMC quando disponíveis.
- Jogo em execução, memória RAM e gráfico das últimas 2 horas com janelas de 5 min, 15 min, 30 min, 1 h e 2 h, navegável no tempo (setas ou arrasto com dois dedos).
- Um ponto por segundo no histórico, com a linha do gráfico quebrada nos intervalos sem coleta (console desligado ou app fechado) — nunca ligando temperatura antiga à nova.
- Ranking dos jogos que mais esquentam, com base nas sessões registradas.
- Notificação permanente com as temperaturas e alerta crítico perto do limite.

**Fontes de dados**
- **Aurora + NOVA** (HTTP 9999): temperaturas, memória, jogo e máximo do SMC.
- **DashLaunch `tempbcast`** (UDP 7030): temperaturas e jogo sem depender do Aurora.

**Arquivos e backup**
- Navegação completa pelo FTP do Aurora: baixar, enviar, renomear, apagar, criar pasta e copiar/mover.
- Backup dos perfis do Xbox 360 com manifesto SHA-256 e restauração verificada arquivo por arquivo.
- Pull-to-refresh, fila de transferência com progresso e cancelamento.

**Modo Cockpit**
- Transforma um celular antigo num painel de desempenho: layout horizontal, tela sempre acesa e visão completa de temperaturas, gráfico, jogo, RAM e conexão.

**Interface**
- Material 3 Expressive: molas, formas que se transformam e dock flutuante.
- Tema claro/escuro, paleta espacial (azul/violeta), Material You e AMOLED preto puro.
- Níveis de animação (completas, médias, rápidas ou desligadas).
- Português, inglês e espanhol.

**Atualizações**
- O app verifica as releases deste repositório, baixa o APK e abre o instalador do Android (checagem automática opcional).

## Capturas de tela

| Painel (Aurora) | Painel (DashLaunch) | Modo Cockpit |
| --- | --- | --- |
| ![Painel](docs/screenshots/Home.png) | ![Painel no modo DashLaunch](docs/screenshots/Home-DashLaunch.png) | ![Modo Cockpit](docs/screenshots/Cockpit-mode.png) |

| Arquivos | Backup | Ajustes |
| --- | --- | --- |
| ![Arquivos](docs/screenshots/Files.png) | ![Backup](docs/screenshots/Backup.png) | ![Ajustes](docs/screenshots/Settings.png) |

## Requisitos

- Xbox 360 destravado (RGH/JTAG ou Bad Update) com **Aurora + NOVA** ativos (o NOVA já vem com o Aurora desde a 0.7b) **ou** DashLaunch com `tempbcast`.
- Celular Android 8.0+ na mesma rede Wi-Fi do console.
- Usuário/senha do FTP do Aurora (padrão `xboxftp` / `xboxftp`) e do NOVA (padrão `xboxhttp` / `xboxhttp`).

## Instalação

Baixe o APK mais recente na aba **[Releases](../../releases)** e instale no celular. Na primeira abertura, informe o IP do console (ou `auto` para descobrir na rede) e as credenciais.

## Tutorial

1. **Deixe o console na mesma rede Wi-Fi do celular.** IP fixo no console ajuda; o campo aceita `auto` para procurar sozinho.
2. **Escolha a fonte de monitoramento** na tela de conexão:
   - **Aurora (NOVA)** — modo completo: temperaturas, memória, jogo e o máximo do SMC. Use as credenciais do NOVA (padrão `xboxhttp`/`xboxhttp`).
   - **DashLaunch** — sem depender do Aurora; leia a seção [Modo DashLaunch](#modo-dashlaunch-tempbcast) para ligar o `tempbcast` no `launch.ini`.
3. **Conecte.** O app abre o Painel com os cards de temperatura, o gráfico e o ranking.
4. **Navegue pelas abas** no dock: Painel, Arquivos, Backup e Ajustes. No Painel, toque no velocímetro para entrar no **Modo Cockpit** (paisagem, tela sempre acesa).
5. **Ajuste o que precisar** em Ajustes: paleta, Material You, AMOLED, unidade °C/°F, idioma, alvos de temperatura por componente, janela padrão do gráfico e atualizações.
6. **Para sair de vez**: voltar na tela principal pergunta "Fechar serviço e sair?" — confirmar encerra o monitoramento em segundo plano (a notificação não fica para trás).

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
├── data/                        # HTTP do NOVA, FTP, tempbcast, histórico, storage, updater, prefs
├── model/                       # estado tipado do monitoramento
├── service/                     # polling em foreground + notificações
├── session/                     # sessão FTP: arquivos, backup, restauração
└── ui/                          # tema, telas, componentes e onboarding
```

## Privacidade

O app só se comunica com o console na sua rede local (HTTP do NOVA, FTP do Aurora e UDP do DashLaunch) e com o GitHub para checar atualizações. Temperaturas, histórico, backups e credenciais ficam no seu aparelho; não há analytics, contas nem servidores próprios.

## Modo DashLaunch (tempbcast)

Além do Aurora/NOVA, o app pode monitorar pelo `tempbcast` do DashLaunch. No `launch.ini` (raiz do USB/HD), na seção `[Settings]`:

```ini
[Settings]
tempbcast = true
temptime  = 1
tempport  = 7030
```

Salve, reinicie o console e escolha **DashLaunch** como fonte no app. Nesse modo não há FTP, RAM livre nem velocidade de ventoinha; as abas Arquivos e Backup mostram um aviso. Para ter os máximos oficiais do SMC nos cards, conecte uma vez pelo Aurora.

Dica: dê permissão de bateria irrestrita ao app. O monitoramento em segundo plano mantém a notificação e continua coletando com a tela apagada.

## Segundo plano

O app não inicia nada por conta própria: enquanto você não abre o app e conecta, nenhuma conexão é feita. O serviço de monitoramento roda com notificação enquanto estiver ativo (inclusive em segundo plano) e só para de vez em **Sair** na tela principal — a notificação não fica para trás.

Para monitorar com a tela apagada, permita o uso irrestrito de bateria (o app pede ao conectar e o status aparece em Ajustes › Monitoramento). Mesmo assim, alguns aparelhos cortam o Wi-Fi quando a tela apaga: nesses casos, mantenha a tela acesa — o **Modo Cockpit** existe justamente para isso (paisagem, imersivo e tela sempre acesa).

Testado em dois aparelhos: no **Motorola Edge 60 Fusion** (mais recente, Android 17) houve perdas ocasionais de conexão com o console em segundo plano; no **LG K40s** (mais antigo, Android 10) a conexão se manteve ininterrupta. No Edge 60 Fusion, o Modo Cockpit (tela acesa) não teve perda nenhuma, e o funcionamento melhorou quando a restrição de bateria foi removida. As restrições de segundo plano variam bastante por fabricante e versão do Android.

## Futuro

Os próximos updates devem ampliar as formas de coletar dados do console. A ideia é utilizar plugins do DashLaunch ao invés de depender somente do Aurora.

## Licença

[GPL-3.0](LICENSE) — software livre para usar, estudar, compartilhar e modificar, mantendo as obras derivadas abertas.

## Créditos

- Ícones: Material Symbols Rounded (Apache 2.0).
- Inspiração de design: [Orion Store](https://github.com/RookieEnough/Orion-Store).
- Aurora, NOVA e Xbox 360 são projetos/marcas de seus respectivos donos; este app é um cliente independente feito pela comunidade.
