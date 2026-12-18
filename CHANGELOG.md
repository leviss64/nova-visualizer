# Changelog

## 2.1 - 2026-12-17

### Adicionado
- **Fonte DashLaunch (`tempbcast`)**: monitoramento por broadcast UDP 7030, sem depender do Aurora:
  - listener com `MulticastLock`, parser dos 512 bytes (temperaturas do SMC, executável, caminho da imagem, Title ID, Media ID, motivo do boot) e descoberta automática do console;
  - nome do jogo derivado da pasta da imagem; "Dashboard" quando o executável é o Aurora;
  - seletor de fonte na tela de conexão e em Ajustes › Monitoramento, com aviso das limitações (sem FTP, sem RAM livre, máximos oficiais só com uma conexão Aurora prévia, requer `tempbcast = true`);
  - no modo DashLaunch as abas Arquivos/Backup avisam que FTP e backups não estão disponíveis;
  - selo da fonte sempre visível no cabeçalho ("via Aurora" / "via DashLaunch").
- **Confirmação ao sair**: voltar na tela principal pergunta "Fechar serviço e sair?"; confirmar encerra o serviço de monitoramento e fecha o app (a notificação não fica para trás), cancelar mantém tudo rodando.
- **Uso irrestrito de bateria**: o app pede a permissão ao conectar e mostra o status em Ajustes › Monitoramento - sem ela o Android suspende a coleta com a tela apagada. A interface também avisa que, em alguns aparelhos, manter a tela acesa (Modo Cockpit) é o que garante a coleta contínua.
- **Gráfico navegável**: as janelas de 5 min, 15 min, 30 min, 1 h e 2 h agora valem de verdade (o eixo X mostra sempre a janela escolhida), as setas andam meia janela no passado e um botão "Ao vivo" volta ao presente. Arrastar com dois dedos sobre o gráfico também desloca a janela no tempo.
- **Atualizações**: chave on/off para checar automaticamente ao abrir, diálogo de atualização na abertura, botão que vira "Última versão instalada" só depois de uma busca manual sem novidades e seção de atualizações agrupada em Ajustes.
- **Tutorial no repositório**: `launch.ini` documentado no README e seção de tutorial no README; a tela de conexão tem a pílula "Tutorial e documentação" abrindo o GitHub.

### Mudado
- **Modo Cockpit** substitui a "tela cheia": painel em paisagem, imersivo e com a tela sempre acesa, com relógio, temperaturas compactas, gráfico, jogo, RAM, ranking e estado da conexão.
- Paleta padrão espacial (azul/violeta) no lugar do verde original; **tema Xbox 360 removido** (ficaram Nova e Material You) — esse tema nunca chegou a ser lançado.
- Material You agora colore também os acentos dos cards de temperatura.
- Cards de temperatura com conteúdo padronizado e **números tabulares** (os dígitos não "tremem" a cada segundo).
- Sensor `case` renomeado para **Carcaça** (en: Chassis, es: Carcasa), sem alvo ideal e sem máximo.
- Legenda do gráfico com rótulos curtos: **CPU, GPU, MEM e CHA** (no espanhol, "CHA (carc.)").
- No Modo Cockpit, o bloco de memória RAM some quando a fonte não informa (modo DashLaunch), em vez de ficar um bloco vazio.
- Marcador de máxima da barra usa só o máximo oficial do SMC (nunca o pico observado); o máximo lido no Aurora é reaproveitado no modo DashLaunch.
- Dock no padrão Orion: pílula animada por item, rótulo expansível e pop do ícone.
- Níveis de animação (completas/médias/rápidas/desligadas) afetam tudo de verdade; em "desligadas" a troca de abas é instantânea.
- Log de atividades no estilo terminal (caixa preta, fonte monoespaçada).
- Coleta do NOVA a cada **1 s** (memória e título a cada 5 s, SMC a cada 60 s), com um ponto por segundo no histórico.
- Versão do app: **2.1** (versionCode 6).

### Corrigido
- Cockpit: o indicador de conexão mostrava "desconectado" no modo DashLaunch mesmo online (ele olhava o FTP, que não existe nesse modo); agora segue a conexão de monitoramento e mostra o IP quando conectado.
- Gráfico: a linha é quebrada em qualquer buraco de coleta (console desligado ou app fechado) em vez de ligar a temperatura antiga à nova; o eixo respeita a janela escolhida e a tela atualiza a cada 1 s (antes: 5 s).
- CSV do histórico no formato simples `hora,cpu,gpu,memória,carcaça`, com ponto decimal fixo (não depende do idioma do aparelho) e sem médias/pontos sintéticos.
- Toque no gráfico escolhia o ponto errado por misturar `Float` com `Long` no timestamp (agora em Double/Long).
- Gráfico com escala robusta (percentis) e quebra de linha em saltos impossíveis (> 12 °C entre pontos).
- Histórico carregado do CSV com pontos fora de ordem/repetidos (ordenado e deduplicado) e leituras corrompidas (fora de 15–95 °C) descartadas na carga.
- Notificação de monitoramento não volta mais depois de "Sair": o serviço era parado só depois da limpeza do FTP (podendo ser reerguido pelo `START_STICKY`), a notificação ficava presa na gaveta mesmo sem serviço, e o loop de coleta podia reenviá-la uma última vez após o encerramento.
- Monitoramento em segundo plano: o serviço segura um `WifiLock` e um `WakeLock` parcial (o Wi-Fi não dorme e a CPU não suspende com a tela apagada) e o listener do tempbcast reabre a porta UDP após erro de socket ou ~30 s sem pacote, em vez de morrer em silêncio na primeira exceção.
- Aviso de FTP pausado aparecia no Painel e no Backup mesmo sem FTP no modo DashLaunch.
- Erro de permissão do `MulticastLock` (`CHANGE_WIFI_MULTICAST_STATE`) declarado no manifesto.
- Diálogos de aviso padronizados no mesmo formato do Material.
- Caminho do FTP do Aurora com barra final normalizado ao subir pasta.
- Interface: rótulos de acessibilidade que faltavam (setas do histórico, menu de arquivos, mostrar/ocultar senha), alvos de toque de 48 dp (opções dos seletores, itens do dock, logo), estado vazio do log e do cartão de memória sem zeros inventados, e raios/tipografia padronizados entre cards e faixas irmãos.

### Otimizado
- Notificação de monitoramento reenviada no máximo a cada 10 s (mudança de conexão continua imediata), em vez de a cada segundo.
- Histórico não reordena os pontos a cada consulta quando eles já estão em ordem cronológica (o caso normal).
- Estatísticas e ranking de jogos recalculados a cada 30 s em vez de 10 s.
- HTTP reaproveita a conexão persistente entre as consultas de 1 s (sem `disconnect()` no sucesso) e consome o corpo de erro.
- APK de release em **1,85 MB**.

## 2.0 - 2026-12-15

Primeira versão nativa do Nova Visualizer (antes uma página HTML dentro de WebView).

### Adicionado
- Interface nativa em Kotlin + Jetpack Compose com Material 3 Expressive (molas, formas que se transformam, dock flutuante).
- **Modo Cockpit**: painel horizontal, imersivo e com a tela sempre acesa, para usar um celular antigo como painel de desempenho.
- **Gerenciador FTP** completo: navegar, baixar, enviar, renomear, apagar, criar pasta e copiar/mover arquivos.
- **Backup de perfis** com manifesto SHA-256 e restauração verificada.
- **Atualizador embutido**: busca releases deste repositório, baixa o APK e abre o instalador.
- **Alvos de temperatura por componente** (só no app), com escalas de referência da arquitetura do Xbox 360.
- Paleta espacial azul/violeta, Material You e AMOLED preto puro.
- Níveis de animação (completas, médias, rápidas ou desligadas) e rótulos do dock opcionais.
- **Espanhol**, além de português e inglês.

### Mudado
- Histórico preciso de **2 horas** em pontos crus (antes: 7 dias com médias de 1 minuto).
- Notificação de temperaturas com som padrão e opção de desligar o monitoramento.
- O sensor antes rotulado como "placa-mãe" agora é exibido como **Carcaça** (é a chave `case` do SMC), sem alvo ideal nem máximo oficial.
- Dock no padrão do Orion: pílula animada por item, rótulo expansível e pop do ícone.

### Corrigido
- Seta de subir pasta na raiz e caminhos com barra final devolvidos pelo FTP do Aurora.
- Erros de backup deixavam de aparecer na aba de arquivos.
- Tratamento de reconexão do FTP e pausa automática enquanto um jogo está em execução.

### Otimizado
- Polling adaptativo e paralelo no serviço de monitoramento.
- Remoção de código e recursos sem uso (strings, campo `target` do estado, cards duplicados de progresso).
