# TeleFlix

Aplicativo Android nativo (**Kotlin + Jetpack Compose**) estilo Netflix que se conecta diretamente à sua conta do **Telegram** (100% no celular, sem servidor externo), cataloga filmes e séries/animes dos seus canais, busca capas e sinopses automaticamente no **TMDB**, reproduz vídeos via streaming progressivo e transmite para **TVs Samsung, LG, outras Smart TVs, Chromecast e Fire TV Stick**.

## Principais Recursos

- **100% no dispositivo (TDLib / MTProto):** Faz login na sua conta do Telegram e lê qualquer canal ou grupo do qual você participa (inclusive privados e com tópicos).
- **Catálogo estilo Netflix:** Banner principal em destaque, *Continuar assistindo*, *Adicionados recentemente*, carrosséis por gênero, filtros (*Todos*, *Filmes*, *Séries*, *Minha Lista*) e busca instantânea.
- **Parser inteligente para canais brasileiros e internacionais:**
  - Vídeo com legenda ou nome descritivo (`Oppenheimer.2023.1080p.WEB-DL.Dual.Audio.mkv`, `Breaking.Bad.S02E09.mkv`, `The_Last_of_Us_T01E03.mp4`, anime `[Sub] Titulo - 12.mkv`).
  - Foto + sinopse seguidos pelos arquivos de vídeo (propaga título, ano, capa e sinopse).
  - Grupos organizados por Tópicos (Forum Topics).
- **Enriquecimento automático com TMDB (com fallback do Telegram):** Capas HD, backdrops, sinopses em português, gêneros, notas e metadados de episódios. Se não encontrar (ou sem chave TMDB), usa a imagem e descrição do próprio Telegram.
- **Player completo (Media3 / ExoPlayer):**
  - Streaming progressivo sob demanda via `TelegramMediaDataSource` (não precisa baixar o filme inteiro antes).
  - Troca de faixas de áudio (dublado/legendado), legendas embutidas e carregamento de `.srt`/`.vtt` local.
  - *Continuar assistindo* salvo automaticamente no banco local (Room).
  - Botão de **Próximo Episódio** para séries/animes.
  - Plano B: **Abrir em player externo (VLC/MX Player)**.
- **Transmissão para TV (DLNA/UPnP + Google Cast + Navegador):**
  - Servidor HTTP local embutido (`NanoHTTPD`) rodando em `ForegroundService` com suporte a `Range` (`206 Partial Content`) e cabeçalhos DLNA.
  - **Smart TVs Samsung, LG e outras:** Descoberta SSDP automática e controle AVTransport SOAP (com suporte `<sec:CaptionInfoEx>` para legendas em TVs Samsung).
  - **Chromecast / Android TV:** Integração nativa via Google Cast Framework.
  - **Fire TV Stick:** Abra o endereço exibido pelo app (`http://<ip-do-celular>:8765`) no **Silk Browser**, ou instale um receptor DLNA gratuito no Fire Stick (ex: AirScreen ou VLC) para aparecer na lista de TVs.
- **Pronto para distribuição pública (GitHub):** Nenhuma chave de API fica fixa no código. Na primeira abertura, um assistente amigável guia qualquer usuário a informar suas próprias chaves gratuitas.

---

## Como obter as chaves gratuitas

### 1. Telegram `api_id` e `api_hash` (obrigatório)
1. Acesse [https://my.telegram.org](https://my.telegram.org) e faça login com seu telefone.
2. Entre em **API development tools**.
3. Crie um app (qualquer nome/título) e copie `api_id` (número) e `api_hash` (texto).

### 2. TMDB API Key v3 (opcional, recomendado)
1. Crie uma conta gratuita em [https://www.themoviedb.org](https://www.themoviedb.org).
2. Acesse **Configurações → API** ([https://www.themoviedb.org/settings/api](https://www.themoviedb.org/settings/api)) e solicite uma chave de desenvolvedor.
3. Copie a **Chave da API (v3)**.

Você pode digitar essas chaves diretamente na tela inicial do app — ou opcionalmente pré-configurá-las no build via `local.properties`:

```properties
TELEFLIX_TELEGRAM_API_ID=1234567
TELEFLIX_TELEGRAM_API_HASH=seu_api_hash_aqui
TELEFLIX_TMDB_API_KEY=sua_chave_tmdb_aqui
```

---

## Estrutura do Projeto

- `:core:domain` — Módulo Kotlin puro (testável sem Android SDK):
  - `MediaFilenameParser` e `ChannelMessageGrouper` (detecção de filmes/séries, temporadas, episódios, qualidade, áudio, blocos foto+vídeo e tópicos).
  - Protocolo DLNA/UPnP (`SsdpProtocol`, `UpnpDeviceXmlParser`, `AvTransportSoapBuilder`).
- `:app` — Aplicativo Android (`com.teleflix.app`):
  - `data/telegram/TelegramClientManager.kt` — Integração TDLib via `dev.g000sha256:tdl-coroutines:19.0.0`.
  - `data/tmdb/` — Cliente Retrofit TMDB com cache por sincronização.
  - `data/local/` — Banco Room (canais, catálogo, múltiplas versões/episódios, progresso de reprodução).
  - `streaming/` — `TelegramChunkReader`, `TelegramMediaDataSource`, `LocalStreamingServer` (NanoHTTPD) e `StreamingForegroundService`.
  - `cast/` — `DlnaCastManager`, `GoogleCastManager`, `CastOptionsProvider` e `CastCoordinator`.
  - `ui/` — Telas Compose estilo Netflix (`Setup`, `Auth`, `Home`, `Detail`, `Player`, `Search`, `Channels`, `Settings`, `CastPickerSheet`).

---

## Como Compilar

### Opção 1: Android Studio
1. Abra a pasta `teleflix` no Android Studio (JDK 21, SDK 36).
2. Aguarde o sync do Gradle.
3. Clique em **Run** ou **Build → Build APK(s)**.

### Opção 2: GitHub Actions (gera o APK automaticamente)
O repositório já inclui [`.github/workflows/android-build.yml`](.github/workflows/android-build.yml).
Basta subir o código para um repositório no GitHub: a cada push, ele executa os testes de `:core:domain`, compila o `app-debug.apk` e disponibiliza para download em **Actions → Artifacts**.

*(Opcional: adicione os Secrets `TELEFLIX_TELEGRAM_API_ID`, `TELEFLIX_TELEGRAM_API_HASH` e `TELEFLIX_TMDB_API_KEY` nas configurações do repositório se quiser embutir chaves no build.)*

### Rodar apenas os testes do núcleo localmente (sem Android SDK)
```powershell
.\gradlew.bat :core:domain:test -PskipAndroidApp=true
```
