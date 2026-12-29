# Noel Notes

Aplicativo Android de notas com visual ciber minimalista em vidro: quatro abas (Notas, Tarefas, Calendário e Atividade), gaveta lateral de extras e um núcleo em Rust ligado à casca Java por JNI.

- **Versão:** 1.3.1 (versionCode 7)
- **Pacote:** `com.noel.notes`
- **Android:** minSdk 26 · targetSdk 35
- **ABIs:** `arm64-v8a`, `armeabi-v7a`, `x86_64`

## Recursos

- **Notas** — lista e editor de notas.
- **Tarefas** — lista de tarefas com concluir, criar, editar e apagar.
- **Calendário** — visão de mês e de dia com o que foi registrado em cada data.
- **Atividade** — heatmap de atividade (o único lugar com verde) e números do uso.
- **Extras** (gaveta à esquerda):
  - **DNS** — consultas DNS (UDP/TCP 53).
  - **Scanner** — varredura de portas TCP.
  - **Estudos** — painel de estudo.
  - **Histórico** — histórico de ações.
  - **Baralhos** — baralhos de estudo.
  - **Cores do app** — tema com 6 predefinições e 16 cores; o texto nunca é verde.
- **Interface** — vidro/blur, cartões com inclinação 3D suavizada e efeito escada ao rolar em todas as abas e painéis de Extras.
- **Permissões** — `INTERNET` e `ACCESS_NETWORK_STATE`, usadas pelas ferramentas de DNS e scanner.

## Estrutura

```
noel-notes/
├── android/
│   ├── AndroidManifest.xml
│   ├── java/com/noel/notes/
│   │   ├── MainActivity.java
│   │   ├── core/NativeCore.java      ponte JNI (init, call, obj)
│   │   ├── net/NetTools.java
│   │   └── ui/                       telas, painéis, vidro, Fx3D, tema...
│   ├── libs/<abi>/libnoel_core.so    binários do núcleo (versionados)
│   └── res/
├── rust/
│   ├── Cargo.toml · Cargo.lock
│   ├── src/    lib, api, model, store, text, date, stats, history,
│   │           dns, scan, study, extras, jni_api
│   └── tests/  api_flow.rs · extras_flow.rs
├── tools/
│   ├── build_rust.sh                 compila o núcleo para as 3 ABIs
│   ├── build_apk.sh                  aapt2 → javac → d8 → zip → zipalign → apksigner
│   └── IconGen.java
├── dist/       APK assinado da versão atual (versionado)
└── keystore/   chave de assinatura (git ignora; nunca versionar)
```

A casca Java não usa Gradle nem AndroidX: é Java 8 compilado direto com `javac`/`d8` pelas ferramentas do Android SDK. O Rust é `cdylib` + `rlib`; `rust/tests` cobre o núcleo sem Android.

## Compilação

Os dois scripts foram feitos para o ambiente local deste aparelho (toolbox Android + Alpine, sem Gradle). Em outra máquina, ajuste os caminhos no topo de cada script.

### 1. Núcleo Rust

Os três `libnoel_core.so` já estão em `android/libs/`. Para regerar:

```sh
linux -c 'sh /work/noel-notes/tools/build_rust.sh'
```

O script usa `rust-lld` do host e o sysroot do NDK r27c, sem NDK clang, e compila para `aarch64-linux-android`, `armv7-linux-androideabi` e `x86_64-linux-android` (páginas de 16 KiB em arm64).

### 2. APK

```sh
sh noel-notes/tools/build_apk.sh
```

Passos: `aapt2 compile` → `aapt2 link` (API 35, min 26, target 35, versão vinda do manifest/script) → `javac -source 8 -target 8` → `d8` → `zip` de `classes.dex` e das libs com `-0` → `zipalign -P 16 4` → `apksigner` v1+v2+v3. Saída em `dist/NoelNotes.apk`; verificação em `tools/logs/`.

`build_apk.sh` aceita `TB` (pasta `bin/` com aapt2, javac, d8, zip, keytool, zipalign, apksigner), `ROOTFS` e `ANDROID_JAR` por variável de ambiente.

O APK é versionado em `dist/NoelNotes.apk` para manter o aplicativo assinado da versão atual salvo no repositório; cada versão nova substitui o arquivo.

### 3. Testes do núcleo

```sh
linux -c 'cd /work/noel-notes/rust && PATH=/root/.cargo/bin:$PATH cargo test --offline'
```

## Instalação

O APK assinado da versão atual está em `dist/NoelNotes.apk`. Para instalar por cima da versão existente (mantém os dados):

```sh
adb install -r dist/NoelNotes.apk
```

Também dá para copiar o APK para o aparelho e abrir pelo gerenciador de arquivos.

## Assinatura

`keystore/` está no `.gitignore` e fica só na máquina que gera o APK. Na primeira execução sem keystore, `build_apk.sh` cria `keystore/noel-notes.jks` e `keystore/keystore.pass` (alias `noelnotes`). Guarde um backup em local privado: para instalar uma versão nova por cima da existente, a assinatura precisa ser a mesma.

## Versões

- **1.3.1 (7)** — efeito escada ao rolar na aba Extras (home e cinco painéis). APK em `dist/NoelNotes.apk`, sha256 `972e8a936e923beddddee29dc93f9dcb63b04afe8f8ec3323b08b03f11c943fa`.
- **1.3.0 (6)** — efeito escada ao rolar nas quatro abas e suavização do 3D.
- **1.2.1 (5)** — correção do 3D travado após o gesto.
