# Deploy remoto do LASTTRO

## Railway recomendado

1. Suba este projeto para um repositorio no GitHub.
2. Entre em https://railway.com e crie um projeto pelo GitHub.
3. Selecione o repositorio do LASTTRO.
4. Em **Variables**, adicione:

```text
HOST=0.0.0.0
MYSQL_URL=valor_do_mysql_no_railway
GOOGLE_CLIENT_ID=seu_client_id_google
GOOGLE_CLIENT_SECRET=seu_client_secret_google
FIREBASE_SERVICE_ACCOUNT_JSON=conteudo_json_da_conta_de_servico_firebase
```

O LASTTRO usa MySQL quando encontra `MYSQL_URL` ou `DATABASE_URL`. No Railway, use a referencia de variavel do servico MySQL.
O site publico nao e mais um PWA. Ele remove o service worker antigo e nao tem manifesto, pagina offline ou notificacoes web. As variaveis `VAPID_*` antigas podem ser removidas do Railway depois do deploy.

### Push Android (Firebase Cloud Messaging)

1. No [Firebase Console](https://console.firebase.google.com/), crie ou selecione um projeto. Se possivel, use o projeto Google Cloud `lasttro` que ja atende o login.
2. Adicione um app Android com o identificador exato `br.app.lasttro`. Baixe `google-services.json` e coloque em `android-native/app/google-services.json` apenas no computador de compilacao. Esse caminho esta no `.gitignore`.
3. Em Configuracoes do projeto > Cloud Messaging, confirme que a Firebase Cloud Messaging API esta ativada.
4. Em Configuracoes do projeto > Contas de servico, gere uma chave privada para o servidor. Coloque o JSON completo na variavel secreta `FIREBASE_SERVICE_ACCOUNT_JSON` do Railway. Nunca coloque essa chave em `public/`, no app Android ou no Git.
5. Faca o deploy do servidor e compile/instale novamente o APK. Autorize as notificacoes no Android. O app registra o identificador do aparelho somente na conta logada; ao sair, ele o remove. O servidor envia avisos FCM em segundo plano quando o agendamento encontra um alerta. O sistema verifica a cada 15 minutos, entre 08h e 22h de Sao Paulo, e evita repeticoes no mesmo dia. O Railway precisa estar ativo para executar essa verificacao.

Sem `google-services.json` no APK ou sem `FIREBASE_SERVICE_ACCOUNT_JSON` no Railway, o push FCM nao funciona. Enquanto a configuracao estiver incompleta, o Android mantem a consulta periodica antiga como fallback, sujeita aos atrasos de bateria do sistema.

A pagina publica fica em `https://www.lasttro.app.br/` e o login/app em `https://www.lasttro.app.br/app`. No Google Cloud, autorize `https://www.lasttro.app.br/api/auth/google/callback` como URI de redirecionamento do cliente OAuth. Se o dominio sem `www` tambem for usado para login, autorize a URI equivalente dele.

### Google Agenda

No mesmo projeto Google Cloud usado pelo login, ative a **Google Calendar API** em APIs e servicos. Em Google Auth Platform > Acesso a dados, adicione o escopo `https://www.googleapis.com/auth/calendar.events.readonly`. O botao **Conectar Google Agenda** usa o cliente OAuth e a URI de retorno ja configurados para o login: `https://SEU_DOMINIO/api/auth/google/callback`. Se o app estiver em modo de teste, adicione o email que vai conectar em **Publico-alvo > Usuarios de teste**. A conexao le eventos do calendario principal; nao altera eventos na conta Google.

Para ver esses mesmos eventos no Calendario Samsung, adicione a conta Google no celular e ative a sincronizacao do Calendario. Eventos salvos somente na conta Samsung nao aparecem na API do Google.

5. O Railway vai usar `railway.json` e `package.json` para iniciar o app.
   O backend com Firebase Admin requer Node.js 22 ou mais recente.

## Render

1. Suba este projeto para um repositorio no GitHub.
2. Entre em https://render.com e crie um **Blueprint** apontando para o repositorio.
3. O Render vai ler o arquivo `render.yaml`.
4. Depois do deploy, abra a URL gerada pelo Render.

O banco fica em JSON na pasta definida por `DATA_DIR`.

No plano gratuito do Render, discos persistentes nao sao aceitos. Por isso o `render.yaml` usa `DATA_DIR=data`, suficiente para testar o app remoto. Para uso real, o ideal e trocar depois para um banco externo ou um plano com disco persistente.

O acesso ao app e feito pelo botao **Entrar com Google**. Configure `GOOGLE_CLIENT_ID` e `GOOGLE_CLIENT_SECRET` e autorize a URI `https://SEU_DOMINIO/api/auth/google/callback` no cliente OAuth do Google Cloud.
