# Changelog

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
