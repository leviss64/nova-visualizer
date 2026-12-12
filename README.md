# Nova Monitor

App Android que monitora um **Xbox 360 destravado (RGH/JTAG ou Bad Update)
rodando o dashboard Aurora com o plugin NOVA**, mostrando temperaturas, jogo
atual e histórico térmico — tudo na rede local, sem nuvem e sem sair da sua casa.

## Licença

Nova Monitor é software livre licenciado sob a [GNU General Public License v3.0 (GPLv3)](https://www.gnu.org/licenses/gpl-3.0.html). Você pode usar, compartilhar e modificar o projeto gratuitamente, inclusive para fins comerciais, desde que qualquer obra derivada permaneça sob a mesma licença e com o código-fonte disponível — para que o projeto continue sempre livre e aberto. O texto completo da licença está no arquivo [LICENSE](LICENSE).

## O que o app faz

- Mostra em tempo real as temperaturas de CPU, GPU, memória e placa-mãe do
  console, com alvo e máximo vindos do SMC.
- Identifica o jogo em execução e lista os jogos que mais esquentam.
- Guarda histórico de até 7 dias e desenha o gráfico de temperaturas.
- Notificação persistente compacta com as temperaturas (sem barra de
  progresso) e alerta crítico quando a CPU/GPU chega perto do limite.
- Descobre o console sozinho na rede Wi-Fi (basta digitar `auto`) ou aceita
  o IP manual.
- Interface em português e inglês, com troca pelo botão no topo do app
  (o app abre no idioma do aparelho).

## Capturas de tela

![Dashboard do Nova Monitor](docs/screenshots/dashboard.png)

![Notificação do Nova Monitor](docs/screenshots/notificacao.png)

## Requisitos

- Xbox 360 destravado (RGH/JTAG ou Bad Update) rodando o dashboard
  **Aurora** com o plugin **NOVA** ativo (API REST na porta 9999 por
  padrão; o app também tenta a porta 80).
- Celular Android 8.0+ (minSdk 26) na mesma rede Wi-Fi do console.
- Usuário e senha do NOVA (padrão: `xboxhttp` / `xboxhttp`).

O NOVA não é um download separado: ele já vem junto com o Aurora
(desde a versão 0.7b) e é carregado automaticamente quando o Aurora
inicia. Se o seu console ainda não tem o Aurora, baixe no site oficial
da Phoenix: https://phoenix.xboxunity.net/

Sem Aurora + NOVA o app não funciona — outros dashboards (o original
da Microsoft, o Series360 etc.) não rodam o NOVA. Para confirmar que
ele está ativo, abra `http://IP-do-seu-console:9999` no navegador: se
aparecer a interface web do NOVA, está tudo pronto para conectar.

## Como usar

1. Abra o app e toque em **Conectar**.
2. Em IP, digite `auto` (descoberta automática) ou o IP do console
   (ex.: `192.168.0.105`).
3. Informe usuário e senha do NOVA e confirme.
4. O monitoramento continua em segundo plano com o serviço em primeiro
   plano; a notificação mostra as temperaturas atuais.

Para sair, toque em **Sair** na tela do app — isso para o monitoramento e
apaga as credenciais salvas.

## Como compilar

> Para usar o app, não precisa compilar nada: baixe o APK pronto na aba [Releases](https://github.com/leviss64/nova-visualizer/releases).

Compilar a partir do código-fonte só é necessário para quem vai desenvolver ou contribuir:

```bash
gradle assembleDebug
# APK em app/build/outputs/apk/debug/app-debug.apk
```

Requer Android SDK (compileSdk 35) e JDK 17. Versões: AGP 8.5.2, Kotlin 2.0.21, Gradle 8.7.

> ℹ️ Ainda não há Gradle Wrapper (`gradlew`) no repositório — o CI usa o Gradle 8.7 do sistema. Para compilar localmente, instale o Gradle 8.7+ com JDK 17. O workflow `.github/workflows/build.yml` compila o APK a cada push na `main` e em Pull Requests.

## Arquitetura

Tudo vivia num único `MainActivity.kt` de 788 linhas. Agora o projeto é
dividido por responsabilidade:

```
app/src/main/
├── AndroidManifest.xml
└── java/com/novamonitor/
    ├── MainActivity.kt          # Activity + WebView + ponte AppBridge
    ├── ui/
    │   └── HtmlUi.kt            # Interface (HTML/CSS/JS) exibida na WebView
    ├── data/
    │   ├── NovaClient.kt        # HTTP da API do NOVA (auth, GET, descoberta)
    │   ├── HistoryStore.kt      # Histórico: detalhe recente + médias/minuto
    │   └── SecurePrefs.kt       # Credenciais em EncryptedSharedPreferences
    └── service/
        └── MonitorService.kt    # Polling em foreground + notificações
```

- **UI:** a tela é uma WebView com HTML embutido (`ui/HtmlUi.kt`). Ela lê o
  estado via `AndroidApp.getState()` e o histórico via
  `AndroidApp.getHistory()` a cada 2 s.
- **Coleta:** `MonitorService` consulta `/temperature`, `/memory`, `/title`
  e `/smc` e publica o estado em JSON (`lastStateJson`), no mesmo formato
  de antes — a UI não precisou mudar.
- **Histórico:** `HistoryStore` persiste os pontos em `historico.csv`
  (diretório interno do app) e mantém em memória só o necessário
  (ver "Otimizações").

## Otimizações aplicadas (refatoração de 09/12/2026)

1. **Histórico e memória (maior gargalo).** Antes: 1 ponto a cada 3 s por
   7 dias (~200 mil pontos em memória), `recomputeStats()` varrendo tudo a
   cada ~30 s, `queryHistory()` copiando/filtrando tudo e poda com
   `removeAt(0)` em `ArrayList` (O(n) por remoção). Agora: detalhe cru só
   dos últimos 10 min + médias de 1 minuto para o restante (~10 mil pontos
   no total), `ArrayDeque` com `removeFirst()` O(1), e o CSV é reescrito
   podado a cada 500 appends e na carga inicial — o arquivo não cresce
   para sempre. As estatísticas de minutos por jogo passaram a ponderar
   cada ponto pelo tempo real que ele representa.
2. **Descoberta do console com early-exit.** Antes: varredura de 254 IPs ×
   2 portas com `invokeAll`, esperando as 508 tentativas mesmo após achar
   o console. Agora: tenta primeiro o último IP que funcionou e, na
   varredura, o primeiro console que responder vence e o resto é cancelado
   (`ExecutorCompletionService` + `shutdownNow`).
3. **Polling paralelo e conexões fechadas.** `/temperature` e `/memory`
   (e `/title` e `/smc` quando é a vez deles) agora são buscados em
   paralelo num pool de 3 threads, em vez de sequenciais. Toda
   `HttpURLConnection` é fechada com `disconnect()` em `finally` (antes
   ficava aberta). O retry de 401 (reautenticar e repetir uma vez) foi
   centralizado em `NovaClient.getJsonAuth`.
4. **Polling adaptativo.** 3 s enquanto joga ou o console está quente
   (≥ 65 °C); 10 s no dashboard com o console frio. O intervalo real é
   registrado em cada ponto, então as estatísticas continuam corretas.
5. **Notificação compacta.** A notificação de status não tem mais barra de
   progresso: título `CPU 62°C • GPU 58°C`, texto
   `Mem 55°C • Placa 48°C • <jogo>`. O canal de status passou de
   `IMPORTANCE_HIGH` para `IMPORTANCE_LOW` (HIGH só no canal de alerta
   crítico) e a notificação só é reenviada quando muda algo relevante
   (≥ 1 °C, troca de jogo ou online/offline) — antes era reenviada a cada
   3 s sem mudar nada.
6. **Segurança.** Senha e token saíram do `SharedPreferences` em texto
   claro e foram para `EncryptedSharedPreferences` (Keystore), com migração
   automática dos dados salvos e fallback para o armazenamento comum se o
   Keystore estiver indisponível. Os nomes das chaves não mudaram, então
   nenhum login salvo é perdido na atualização.
7. **Build.** Release com R8 (`minifyEnabled` + `shrinkResources`) e regras
   de ProGuard preservando a ponte `JavascriptInterface`, o serviço e as
   classes de segurança. O workflow de CI passou a rodar também em Pull
   Requests.

### Decisões conscientes (não são bugs)

- **Tráfego HTTP sem TLS continua liberado** (`usesCleartextTraffic`).
  O NOVA só serve HTTP na rede local e não tem endpoint HTTPS. Um
  `networkSecurityConfig` estático não consegue expressar "qualquer IP
  privado da LAN" — restringir por domínio quebraria a descoberta
  automática. O risco é mitigado na prática porque o app só se conecta ao
  IP do console configurado/descoberto na LAN, nunca a servidores públicos.
- **Sem OkHttp/Coroutines por enquanto.** A paralelização foi feita com o
  `ExecutorService` da plataforma e o `disconnect()` em `finally`, que
  resolvem o problema sem novas dependências nem reescrita do serviço.
- **Sem Room.** A agregação por minuto + poda do CSV resolve o gargalo de
  memória com a estrutura atual; migrar para Room é um próximo passo
  possível, não necessário agora.

## Privacidade

O app só fala com o console na rede local. Nenhum dado sai do celular:
temperaturas, histórico e credenciais ficam no aparelho. Não há analytics,
contas nem servidores externos.
