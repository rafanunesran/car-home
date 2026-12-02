# Car Home

Tela inicial (launcher) para a central multimídia ADAK-LINK8WF-PLUS (Android 14, tela vertical).

- **Faixa de cima (10%)**: até 6 manômetros (arco, ponteiro clássico, digital ou barra). Valores vêm do
  Torque Pro (API de plugins) ou de conexão direta com adaptador OBD2 ELM327 por Bluetooth.
- **Meio (80%)**: Waze em janela de formato livre, ou em tela cheia com as barras flutuando por cima.
- **Faixa de baixo (10%)**: relógio + clima (Open-Meteo, pela localização) e player de música
  (Spotify) com playlists salvas.
- Arrastar para cima abre a lista de apps.

## Compilar

Usa as ferramentas Android do Ubuntu (`aapt`, `dalvik-exchange`, `zipalign`, `apksigner`,
`android-sdk-platform-23`) e, para compilar o Java, o `android-all` do Robolectric
(Maven Central: `org.robolectric:android-all:14-robolectric-10818077`) como bootclasspath.

```
sudo apt install aapt android-sdk-platform-23 dalvik-exchange zipalign apksigner
export JAVA_SDK=/caminho/android-all-14-robolectric-10818077.jar
export CARHOME_KS_PASS='senha-do-keystore'
./build.sh            # gera build/CarHome.apk
```

O keystore de assinatura (`carhome.keystore`) não fica no repositório. Use sempre o mesmo para
conseguir instalar atualizações por cima.

## Estrutura

- `HomeActivity` tela inicial, Waze no meio, menus
- `Bars` faixas de cima e de baixo (manômetros, clima, player)
- `GaugeView` desenho dos 4 estilos de manômetro
- `TorqueClient` cliente da API de plugins do Torque Pro
- `ObdDirect` conexão direta ELM327 (PIDs padrão do modo 01 + ATRV)
- `OverlayService` modo barras flutuantes
- `MediaListener` leitura da música tocando (acesso a notificações)
- `Weather` clima pela Open-Meteo
- `AppsActivity` lista de apps

## Página de download (Vercel)

A pasta `web/` tem uma página simples para baixar o APK direto pelo navegador da central.
Na Vercel: Add New > Project > importe este repositório e em **Root Directory** escolha `web`
(Framework: Other, sem comando de build). A cada versão nova, copie `build/CarHome.apk` para
`web/CarHome.apk`, atualize a versão no `web/index.html` e faça o commit.
