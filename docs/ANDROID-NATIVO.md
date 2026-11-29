# LASTTRO Android nativo

Abra `android-native/` no Android Studio. O projeto antigo em `android/` e uma
Trusted Web Activity que abre o site; este projeto novo usa Kotlin e Jetpack
Compose para renderizar as telas no Android, sem WebView ou TWA.

As abas ativas sao Visao geral, Financeiro (Conta, Movimentacoes, Planilha,
Investimentos, Lasttro Bank e Extrato), Metas, Faculdade (Tarefas e Estudos) e
Calendario. Os dados continuam no servidor e no MySQL da conta existente. O
aplicativo nao copia nem migra o banco de dados do Railway.

## Antes do primeiro login

Publique `server.js` e `mobile-auth.js` no servico existente. O login nativo usa
o Google no navegador, recebe um codigo de uso unico pelo link `lasttro://auth`
e o troca por uma sessao no servidor. O APK nao inclui credenciais Google nem
uma copia dos dados. Sem a API nova publicada, o login nativo nao funciona.

Confirme que `https://www.lasttro.app.br/api/health` responde antes de instalar.
O dominio configurado em `ApiClient.kt` e `https://www.lasttro.app.br`.

## Compilar e instalar

No Android Studio, abra `android-native/`, aguarde o Gradle sincronizar, conecte
o celular por USB, selecione o aparelho e clique em **Run app**. O pacote e
`br.app.lasttro`, com `versionCode` 2 e Android minimo 7.0 (API 24).

Pelo PowerShell:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
cd android-native
.\gradlew.bat assembleDebug
```

O APK fica em `android-native/app/build/outputs/apk/debug/app-debug.apk`.
Ele e de **depuracao**, nao um pacote para publicar na Play Store.

Se o Android disser que nao pode atualizar o app anterior, as assinaturas de
depuracao sao diferentes. Isso pode acontecer ao alternar entre APKs gerados
por maquinas ou keystores diferentes. Nesse caso, desinstale apenas o app
anterior e instale este APK; os dados remotos do MySQL nao sao apagados, mas
sera necessario fazer login novamente. Para evitar isso nas proximas versoes,
use sempre a mesma chave de assinatura. A variavel `LASTTRO_DEBUG_KEYSTORE`
permite apontar para uma chave debug ja existente.

## Integracoes e limites

- Extrato: o Android abre o seletor de arquivos para salvar o PDF do mes.
- Calendario: integra o Google Agenda pela API atual ou le, com permissao, as
  agendas sincronizadas no aparelho (inclusive as exibidas pelo Samsung Calendar).
- Foto da conta: usa o seletor de imagens do Android e salva no perfil existente.
- Notificacoes: apos a permissao do Android, o app verifica avisos do servidor
  periodicamente em segundo plano. O sino mostra os avisos e permite dispensar
  cada um ou limpar todos. Nao usa a assinatura push do PWA.
- O login, a navegacao e o PDF nao foram testados em aparelho nesta sessao;
  nenhum dispositivo apareceu em `adb devices`.
