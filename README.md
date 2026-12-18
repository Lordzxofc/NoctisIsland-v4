# Noctis Island (V4)

Ilha Dinâmica AMOLED minimalista (preto e branco) para Android (otimizada para POCO X5 5G / HyperOS), **100% offline e sem root**.

## O que mudou na V4
- **Removido `BackTapDetector` (toque traseiro / acelerômetro):** acabou o pause acidental no YouTube ao mexer no celular e reduziu consumo em segundo plano. Mantidos apenas os gestos diretos na pílula (toque, segurar, deslizar e bolha satélite).
- **Barrinha recolhida limpa:** nada de excesso de informações ou velocidade de rede. Em música, exibe só a capa arredondada (com *crossfade*) e as barrinhas fluidas.
- **Visualizador de áudio 120 Hz:** física de ataque rápido / queda lenta, 5 bandas FFT com *noise gate* e ganho automático, 3 estilos (`Barras`, `Onda`, `Pontos`), cor branca AMOLED ou extraída da capa, e animação orgânica automática quando o `Visualizer` nativo falha ou devolve zeros.
- **Modo inteligente para vídeo + paisagem:** apps de vídeo (YouTube, Netflix, etc.) não poluem a ilha mesmo fora da tela cheia, e em paisagem/tela cheia a ilha se oculta automaticamente.
- **Novos recursos no painel expandido (sem poluir a barrinha):**
  - Histórico local das últimas 20 notificações (*Mini Inbox*)
  - Progresso de downloads na ilha
  - Sleep Timer de mídia (15 / 30 / 60 min)
  - Modo Foco / Pomodoro (25/5 min, com Não Perturbe opcional)
  - Card temporário de Bluetooth (nome + bateria quando informado)
  - Botão **Manter tela ligada** (`FLAG_KEEP_SCREEN_ON`)
  - Até 4 atalhos rápidos de apps no painel expandido
  - Avisos rápidos de sistema (Wi-Fi, Modo Avião, Não Perturbe) e próximo alarme ao desbloquear
- **Polimentos técnicos:** potência de carregamento (W) com média móvel de 6 amostras, animações com mola (`SpringAnimation`), filtro de notificações duplicadas, recuperação automática do overlay no HyperOS, ícone discreto de lanterna acesa (toque apaga) e `actions/setup-java@v5` no workflow.

## Como compilar no GitHub Actions
1. Extraia este ZIP em uma pasta no computador (ex.: `C:\GitHub\NoctisIsland-v4`).
2. Crie um repositório no GitHub (ou atualize o existente) e envie **todos os arquivos**, inclusive a pasta oculta `.github/workflows/build-apk.yml`.
   - **Dica:** se usar o upload pelo navegador e o GitHub ignorar a pasta `.github`, crie manualmente `.github/workflows/build-apk.yml` via **Add file → Create new file** e cole o conteúdo do arquivo local.
3. Na aba **Actions**, aguarde o ícone verde e baixe **`NoctisIsland-v4-debug`** em **Artifacts**.

## Primeiro uso no HyperOS (POCO X5 5G)
1. Antes de instalar por cima da V3, se o Android exibir conflito de assinatura, exporte seu backup JSON na V3 (se quiser) e desinstale a V3.
2. Após instalar a V4, se aparecer **"Configuração restrita"**: segure o ícone do app → **Informações do app** → role até o fim (ou menu `⋮`) → **Permitir configurações restritas**.
3. Conceda **Acessibilidade** e **Acesso a Notificações** pelo próprio app.
4. No HyperOS: ative **Início automático** e defina **Economia de bateria** como **Sem restrições**.
5. Opcional: conceda **Dispositivos próximos** (para nome/bateria do Bluetooth), **Microfone** (apenas para leitura real do `Visualizer` — sem isso a barra usa onda orgânica suave) e **Não Perturbe** (apenas para o Pomodoro silenciar alertas).
