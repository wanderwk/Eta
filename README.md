# Eta

**Português (Brasil)** | [English](README_EN.md) | [简体中文 (projeto original)](https://github.com/Mangi-11/Eta)

[![GitHub Stars](https://img.shields.io/github/stars/wanderwk/Eta?logo=github&label=Stars&color=1677FF)](https://github.com/wanderwk/Eta/stargazers)
[![Downloads das Releases no GitHub](https://img.shields.io/github/downloads/wanderwk/Eta/total?logo=github&label=Downloads&color=1677FF)](https://github.com/wanderwk/Eta/releases)
![minSdk 34](https://img.shields.io/badge/minSdk-34-3DDC84?logo=android&logoColor=white)
![Integrações profundas com ColorOS e HyperOS](https://img.shields.io/badge/Integra%C3%A7%C3%B5es%20de%20ROM-ColorOS%20%26%20HyperOS-1677FF)
[![Licença GPL-3.0](https://img.shields.io/github/license/wanderwk/Eta?color=1677FF)](LICENSE)

> **Este é um fork** do projeto original [Mangi-11/Eta](https://github.com/Mangi-11/Eta), mantido por [蛮吉 (Mangi-11)](https://github.com/Mangi-11). Todo o crédito pelo Eta é do projeto original; este fork adiciona a tradução para português brasileiro e as melhorias listadas em [Melhorias deste fork](#melhorias-deste-fork). A licença continua sendo a GPL-3.0.

**Um assistente de IA em nível de sistema e agente móvel para Android na era dos LLMs.**

O **Eta** é um agente de IA feito para celulares e dispositivos móveis, combinando o planejamento e a execução autônomos de agentes de código como o [Codex](https://openai.com/codex/) com a experiência de operar a interface entre aplicativos, como a do [assistente de celular Doubao](https://o.doubao.com/).

Tendo como referência os assistentes de sistema pré-instalados pelas fabricantes, o Eta se integra profundamente aos serviços do Android, às ROMs das fabricantes e aos dados do aparelho — **com o objetivo de entregar uma experiência de celular com IA de verdade na era dos LLMs**:

- **Contexto pessoal completo**: acessa diretamente dados do sistema, dados da fabricante e a **Memória Xiaobu** (incluindo posts e resumos de vídeos salvos do Xiaohongshu, Douyin e Bilibili) para recuperar notificações, SMS e códigos de verificação, chamadas, fotos (busca por texto e por imagem), resumos de gravações, notas, dados de saúde, área de transferência, imagens de conversas, contas, itinerários, pedidos de entrega e muito mais.
- **Ações nativas do sistema e dos aplicativos da fabricante**: chama APIs do Android e interfaces nativas para gerenciar eventos de calendário, alarmes, temporizadores, notas do sistema e controles do aparelho, enquanto executa tarefas entre aplicativos silenciosamente em uma **tela virtual** confiável em segundo plano.
- **Assistente digital nativo e pontos de entrada do sistema**: defina o Eta como assistente digital padrão do Android para acordá-lo com o contexto da tela pelo botão de ligar (substituindo os antigos hooks Xposed para Breeno e Super XiaoAI), com Live Updates / Fluid Cloud do Android 16+, além de roteamento do botão de ligar (Eta ou Gemini) e o Circle to Search do Google em ROMs compatíveis.
- **Runtime de agente completo e extensões**: implementa seu próprio Agent Runtime e Agent Loop, com Subagents em paralelo, tarefas agendadas, terminal PTY móvel e ambiente Linux, geração de imagens por IA, memória de longo prazo, Skills, MCP e companhia de personagens Tavern.

Traga sua própria **chave de API (BYOK)** ou entre com uma **assinatura Codex (ChatGPT) / Grok** — você escolhe o modelo. Requer **Android 14+** em celulares de qualquer marca, com os recursos principais disponíveis sem root; Root e LSPosed desbloqueiam a tela virtual em segundo plano, o contexto pessoal profundo e os pontos de entrada da ROM.

[Baixar o APK](https://github.com/wanderwk/Eta/releases) · [Melhorias deste fork](#melhorias-deste-fork) · [Exemplos de uso](#exemplos-de-uso) · [Capacidades](#capacidades-principais) · [Permissões](#permissões-e-dispositivos) · [Primeiros passos](#primeiros-passos) · [Por que criei o Eta](docs/WHY_ETA_EN.md)

## Melhorias deste fork

Este fork adiciona ao Eta original:

- **Interface 100% em português brasileiro** — todos os textos da interface traduzidos para pt-BR, disponível como opção de idioma nas configurações (além de inglês e chinês simplificado/tradicional).
- **Bolha flutuante** sobre outros aplicativos, com painel rápido de ações próprias do Eta: **Perguntar**, **Marcar área**, **Copiar texto da tela** e **Abrir o Eta**. A bolha é arrastável, gruda na borda e fica discreta quando ociosa. Dois modos: **somente durante tarefas em segundo plano** (padrão — aparece com uma tarefa rodando e some ao terminar) ou **sempre ativa**.
- **Marcar área** — ao ativar sobre outro aplicativo, a tela escurece e você arrasta para selecionar uma região; o Eta extrai e permite copiar os textos daquela área, recorta a imagem e permite perguntar ao Eta já com o texto e o recorte anexados.
- **OCR offline (ML Kit)** — reconhecimento de texto no próprio aparelho para áreas marcadas em imagens, PDFs e jogos, sem depender de internet nem gastar tokens do modelo.
- **Traduzir tela** — tradução da tela ou da área marcada para português, direto no painel de resultado.
- **Gestos na bolha** — toque duplo abre direto o Marcar área; deslize rápido abre/fecha o painel rápido.
- **Tile nas configurações rápidas e widget na tela inicial** — chame o Eta e ligue/desligue a bolha pela cortina de notificações ou pela tela inicial, sem abrir o aplicativo.
- **Economia de bateria** — tarefas agendadas pausam automaticamente com a bateria baixa e fora da tomada, com limiar de bateria ajustável.
- **Tudo com liga/desliga nas configurações** — cada uma dessas opções pode ser ativada ou desativada a qualquer momento nas configurações do assistente flutuante.
- **Compilação release oficial via GitHub Actions** — o APK release é gerado pelo workflow deste fork (veja [Compilação e download](#compilação-e-download)).

## Exemplos de uso

- **Perguntas sobre a tela e ações no lugar pelo botão de ligar** — *Segure o botão de ligar para perguntar direto sobre o que está na tela, ou peça para o Eta preencher formulários, escrever e enviar avaliações de entrega e resolver outras tarefas no aplicativo atual.*
- **Mexer no Android e módulos Magisk** — *"Inspecione as propriedades e arquivos de configuração atuais do meu celular, escreva um módulo Magisk sob medida para este aparelho, empacote e instale direto."*
- **Diagnóstico e depuração ao vivo do aparelho** — *Apareceu um problema estranho, como consumo de bateria, notificações sumindo, conflito de permissões ou um aplicativo fechando? Peça para o Eta inspecionar o estado do sistema, puxar logs recentes do logcat ou analisar o APK para encontrar e resolver a causa.*
- **Vibe Coding direto no celular** — *Escreva código, compile projetos, clone repositórios e rode testes em qualquer lugar usando um ambiente Linux completo e o shell root do próprio Android, ou rode Claude Code e Codex no terminal PTY de toque; ao compilar aplicativos Android ou módulos de sistema, o agente pode inspecionar o estado do aparelho ao vivo, os internos do sistema e até descompilar componentes do sistema no próprio dispositivo.*
- **Usar a Memória Xiaobu e dados pessoais** — *"Pegue meus guias salvos do Xiaohongshu, resumos de vídeos do Douyin, contas e passagens aéreas da Memória Xiaobu, monte o itinerário da semana que vem no meu calendário e coloque um alarme para a manhã da partida."*
- **Tarefas entre aplicativos em silêncio, em segundo plano** — *Sem caçar menus em aplicativos desconhecidos ou pouco usados — por exemplo: "Abra o aplicativo da minha companhia aérea, ache a seleção de assento e escolha um lugar na janela enquanto continuo vendo meu vídeo; me passe o controle na tela de confirmação."*
- **Resumos agendados e pesquisa em paralelo** — *"Todo dia às 8h, compile as notificações de ontem e a agenda de hoje e me avise se algo mudar — ou dispare vários Subagents para pesquisar em paralelo."*
- **Companhia emocional e interpretação de personagens** — *Crie seu próprio personagem ou importe cartões do SillyTavern com worldbooks e memória de história isolada; com o contexto pessoal do seu celular, seu companheiro entende sua rotina e pode conferir sua agenda, colocar alarmes ou operar aplicativos diretamente.*

## Veja em ação

| Ativação nativa pelo botão de ligar | Tela virtual em segundo plano | Prévia ao vivo e assumir o controle |
| :---: | :---: | :---: |
| ![Ativação nativa pelo botão de ligar](docs/Screenshots/assistant_wake.jpg) | ![Tela virtual em segundo plano](docs/Screenshots/virtual_display_capsule.jpg) | ![Prévia ao vivo da tela virtual e assumir o controle](docs/Screenshots/virtual_display_preview.jpg) |

| Contexto pessoal completo | Vibe Coding no celular | Terminal PTY de toque |
| :---: | :---: | :---: |
| ![Contexto pessoal completo](docs/Screenshots/personal_context.jpg) | ![Vibe Coding no celular](docs/Screenshots/vibe_coding.jpg) | ![Terminal PTY de toque](docs/Screenshots/terminal_tui.jpg) |

| Configurações | Breeno assumido (legado) | Personagens e companhia |
| :---: | :---: | :---: |
| ![Configurações](docs/Screenshots/settings.jpg) | ![Breeno assumido (legado)](docs/Screenshots/chat_breeno_analysis.jpg) | ![Personagens e companhia](docs/Screenshots/characters.jpg) |

## Capacidades principais

### Assistente em nível de sistema e contexto pessoal

- **Contexto pessoal completo**: recupera histórico de notificações, calendário, localização, SMS e códigos de verificação, contatos, registro de chamadas, fotos (OCR e busca visual), gravações, área de transferência, resumos de saúde e imagens de conversas. No ColorOS, o Eta também se conecta diretamente à **Memória Xiaobu** e ao **Serviço de Busca Agregada do ColorOS (DMP)** — abrindo seus posts e resumos de vídeos salvos do Xiaohongshu / Douyin / Bilibili, notas de voz, coleções de memória, contas, itinerários, pedidos de entrega, notas, resumos de gravações e lugares salvos para qualquer modelo que você escolher.
- **Ações nativas do sistema e dos aplicativos da fabricante**: chama diretamente APIs do Android e dos aplicativos da fabricante para gerenciar calendários, alarmes, temporizadores, notas do sistema e controles do aparelho (brilho, volume, Não Perturbe, lanterna, Wi-Fi, Bluetooth, ponto de acesso, NFC, congelamento de aplicativos etc.).
- **Assistente digital nativo e pontos de entrada**: defina o Eta como assistente digital padrão do Android para ativação pelo botão de ligar com contexto da tela (substituindo os antigos hooks Xposed para Breeno e Super XiaoAI); suporta Live Updates / Fluid Cloud / Super Island do Android 16+, reconhecimento de voz segurando para falar (Qwen / Doubao / MiMo / DeepSeek) e TTS com vários motores; ROMs compatíveis adicionam roteamento do botão de ligar (Eta, Gemini ou padrão da fabricante, com sincronização automática do assistente padrão) e o Circle to Search do Google (segurar a alça / pressionar com dois dedos).
- **Interface gráfica e tela virtual em segundo plano**: combina acessibilidade e capturas de tela sem perda para controle entre aplicativos; opera no lugar, na tela principal, ou por padrão em uma tela virtual confiável e silenciosa em segundo plano com Root ou LSPosed, com uma sobreposição flutuante magnética que oferece prévia em miniatura ao vivo, recolhimento na borda e assumir o controle na hora ou passar para a tela principal com um toque.

### Orquestração autônoma e caixa de ferramentas móvel

- **Subagents em paralelo**: despacha várias subtarefas ao mesmo tempo em contextos isolados — com suporte a sandbox somente leitura, clonagem `fork` que preserva o cache de prompt e retomada entre turnos — com um modelo trabalhador rápido e leve opcional para pesquisa e código em paralelo, além de inspeção ao vivo e controles individuais de parada no chat.
- **Tarefas agendadas**: suporta execução em segundo plano única, recorrente e via Cron, com alertas só quando algo muda ou arquivamento silencioso — criáveis e gerenciáveis direto na conversa.
- **Terminal móvel, Linux e Vibe Coding**: entrega capacidades completas de agente de código em nível de desktop — edição de arquivos, busca e execução de shell — apoiadas por um ambiente Linux Alpine / Debian completo (PRoot sem root ou chroot com root), para você escrever código e compilar projetos livremente no celular; inclui ainda um console PTY redesenhado e construído para dispositivos móveis de toque, que roda TUIs como Claude Code e Codex, além de daemons em segundo plano e gerenciamento de arquivos.
- **Navegador web e geração de imagens por IA**: busca na web e um navegador embutido pronto para você assumir o controle; texto-para-imagem e edição de imagens nativos em 6 provedores (Gemini, OpenAI, xAI, Doubao, Qwen, SiliconFlow), com cartões no chat e galeria.

### Modelos, extensões e uso diário

- **Ecossistema de modelos**: suporta os protocolos OpenAI (Chat Completions / Responses), Anthropic e Gemini (incluindo Google Cloud Vertex AI); inclui 12 provedores embutidos, endpoints personalizados, importação do catálogo `models.dev` e **login com assinatura Codex (ChatGPT) / Grok**.
- **Companhia emocional e ecossistema Tavern**: crie personagens personalizados e mantenha compatibilidade com o ecossistema SillyTavern — com importação e exportação de cartões de personagem PNG / JSON, personas de usuário, worldbooks embutidos, memória de história isolada e edição/regeneração no lugar — ainda acessando o contexto pessoal e as ferramentas do seu celular.
- **Memória e extensões**: memória de longo prazo local em `MEMORY.md`, Skills do GitHub ou de ZIP e ferramentas MCP remotas via Streamable HTTP.
- **Acabamento nativo**: enfileiramento e direcionamento durante a execução, ramificação de conversas, renderização nativa de matemática em LaTeX, interface nativa **Miuix** e localização em português brasileiro, inglês e chinês simplificado/tradicional.

## Onde o Eta se encaixa

A maioria das ferramentas móveis de IA hoje cai em dois campos:

- **Assistentes pré-instalados das fabricantes** têm pontos de entrada nativos no botão de ligar, APIs próprias e dados privados no aparelho, mas continuam fechados — presos aos modelos da fabricante e a fluxos predefinidos.
- **Agentes móveis de terceiros** já vão bem com modelos BYOK, sandboxes Linux, Skills e permissões padrão do sistema, mas a maioria continua sendo aplicativos isolados, construídos sobre interfaces genéricas — raramente chegando fundo nos internos do Android, nos ecossistemas das fabricantes ou nos pontos de entrada em nível de sistema.

**O Eta quer unir os dois mundos**: juntando a liberdade de escolha de modelo e as capacidades completas de agente autônomo (Subagents em paralelo, tarefas agendadas, terminal PTY de toque e Linux, geração de imagens por IA, Skills, MCP e companhia de personagens Tavern) com integração profunda ao Android e à ROM — trazendo um ponto de entrada de assistente digital nativo, tela virtual confiável em segundo plano, contexto pessoal completo e controle do aparelho em nível root em um único runtime.

> Leia a história completa por trás do Eta, os limites do ecossistema móvel de IA e nossa visão de longo prazo em **[Por que criei o Eta](docs/WHY_ETA_EN.md)** (em inglês).

## Permissões e dispositivos

- **Aparelho padrão (sem root)**: chat e modelos completos, companhia emocional e cartões de personagem Tavern, geração de imagens por IA, Subagents, tarefas agendadas, memória / Skills / MCP, web e navegador, terminal padrão e Linux via PRoot, calendário / notificações / localização / uso de aplicativos, interface gráfica na tela principal e assistente digital nativo do Eta.
- **Aparelho com root**: tela virtual em segundo plano, controles do sistema e ações nativas dos aplicativos da fabricante (gerenciamento de alarmes / notas), gerenciamento de aplicativos, contexto pessoal profundo (SMS / chamadas / busca no conteúdo de fotos / saúde / imagens de conversas) e shell root e chroot.
- **LSPosed + ROM compatível**: tela virtual em segundo plano, roteamento do botão de ligar no ColorOS / HyperOS (Eta ou Gemini), acesso direto à Memória Xiaobu e Circle to Search do Google (segurar a alça / pressionar com dois dedos).

Veja [Suporte a dispositivos e permissões](docs/ROOTLESS_SUPPORT.md) para os detalhes completos (em chinês).

## Primeiros passos

1. Baixe e instale o APK das [Releases](https://github.com/wanderwk/Eta/releases), depois abra **Provedores de modelo** para configurar uma chave de API (ou entre com Codex / Grok) e adicione um modelo.
2. Abra **Permissões** para conceder as permissões de que você precisa e, nas configurações do sistema, ative a inicialização automática e trave o Eta nos Recentes.
3. *(Opcional)* Abra **Ambiente de ferramentas Linux** para instalar uma distribuição Linux e ferramentas comuns.
4. *(Opcional, para aparelhos com Root / LSPosed)* Conceda acesso Root ao Eta, ative o módulo do Eta no LSPosed Manager, selecione os escopos necessários e reinicie o aparelho.

> **Nota de privacidade**: o contexto das tarefas, imagens e saídas das ferramentas são enviados ao provedor de modelo que você configurou. Resultados brutos de ferramentas sensíveis e MCP ficam fora do histórico local do chat, e as conversas suportam exportação em Markdown e backup/restauração completos.

## Compilação e download

A versão release oficial deste fork é compilada pelo **GitHub Actions**: a cada push na branch `main` (ou execução manual do workflow), o Actions compila somente o APK release (`:app:assembleRelease`) e o disponibiliza como artefato da execução, além das [Releases](https://github.com/wanderwk/Eta/releases) quando publicadas. Para baixar, abra a aba **Actions** deste repositório, entre na execução mais recente concluída e baixe o artefato do APK release (o download de artefatos exige login no GitHub).

> **Aviso de assinatura**: sem os secrets fixos `ETA_RELEASE_*` configurados, cada compilação no Actions usa uma chave de assinatura efêmera gerada no próprio runner. Nesse caso, o APK release instala normalmente, mas **não instala por cima** de versões anteriores nem do Eta original, pois a assinatura muda a cada build. Para uma assinatura estável — e atualizações instalando por cima — configure os quatro secrets `ETA_RELEASE_*` conforme o guia em [.github/RELEASING.md](.github/RELEASING.md).

## Documentação

*(Os documentos de implementação abaixo estão em chinês, salvo indicação contrária.)*

- [Por que criei o Eta](docs/WHY_ETA_EN.md) — Motivação, observações sobre o ecossistema móvel de IA e visão de Agentic OS *(em inglês)*
- [Suporte a dispositivos e permissões](docs/ROOTLESS_SUPPORT.md) — Escopo sem root / com root / LSPosed e limites em segundo plano
- [Implementação técnica](docs/TECHNICAL.md) — Ferramentas de dispositivo, recuperação de dados pessoais, navegador, terminal e integração com o sistema
- [Agent Runtime](docs/AGENT_RUNTIME.md) — Loop do agente, provedores, direcionamento, ferramentas de arquivo e recuperação
- [Configuração de voz](docs/VOICE.md) — Configuração de reconhecimento e síntese de voz online
- [Personagens](docs/CHARACTERS.md) — Compatibilidade com cartões Tavern, worldbooks e memória de história
- [Entrada de sistema no HyperOS](docs/HYPEROS_SYSTEM_ENTRY.md) — Roteamento do botão de ligar e Circle to Search no HyperOS
- [Componentes nativos do terminal](docs/TERMINAL_NATIVE.md) — Compilação dos componentes PTY e PRoot embutidos

## Pull requests e contribuições

Pull requests externos estão fechados no projeto original; somente commits de colaboradores são aceitos.

Na era da IA, lidar com PRs externos ficou mais difícil do que antes: entre os muitos PRs gerados por IA, as capacidades dos modelos e o nível dos contribuidores variam muito, e é fácil deixar passar código de baixa qualidade gerado por IA. Somando um fluxo tedioso — alinhar a arquitetura, ir e voltar em discussões e ainda ter que revisar o código e testar por conta própria —, é exaustivo e custa bem mais do que implementar uma issue internamente com IA. É mais fácil escrevermos nós mesmos.

Para pedidos de recursos, relatos de bugs ou contribuições ao projeto original, compartilhe suas ideias ou **prompts** direto nas [Issues](https://github.com/Mangi-11/Eta/issues) e nos comentários, para a IA ler o contexto e implementar diretamente. Obrigado pela compreensão e pelo apoio!

## Referências e agradecimentos

- [Pi Coding Agent](https://github.com/earendil-works/pi): a principal referência para o runtime de agente do Eta, incluindo o loop do agente, chamadas de ferramentas, direcionamento e gerenciamento de estado das transcrições.
- [OmniBot](https://github.com/omnimind-ai/OmniBot): um projeto de referência para agentes de IA no Android.
- [libxposed API](https://github.com/libxposed/api): a API Xposed moderna.
- [Miuix](https://github.com/compose-miuix-ui/miuix): biblioteca de componentes de interface.

## Licença

Copyright © 2026 [蛮吉 (Mangi-11)](https://github.com/Mangi-11)

Este projeto é de código aberto sob a GPL-3.0; veja [LICENSE](LICENSE) para detalhes.

<sub>Comunidade do projeto original: <a href="https://linux.do">LINUX DO</a></sub>
