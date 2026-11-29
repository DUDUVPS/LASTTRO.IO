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
VAPID_PUBLIC_KEY=sua_chave_publica_de_push
VAPID_PRIVATE_KEY=sua_chave_privada_de_push
VAPID_SUBJECT=mailto:seu_email@gmail.com
```

O LASTTRO usa MySQL quando encontra `MYSQL_URL` ou `DATABASE_URL`. No Railway, use a referencia de variavel do servico MySQL.
O site publico nao e mais um PWA. As chaves `VAPID_*` sao opcionais e servem apenas para assinaturas web antigas ainda existentes. O site remove o service worker antigo e nao oferece novas assinaturas web. O aplicativo Android nativo consulta `/api/mobile/alerts` em segundo plano e mostra avisos do sistema mesmo com o app fechado, desde que as notificacoes estejam autorizadas e haja rede. O Android pode adiar a consulta para economizar bateria; ela nao e um push instantaneo. O servico web do Railway precisa permanecer ativo para responder as consultas.

A pagina publica fica em `https://www.lasttro.app.br/` e o login/app em `https://www.lasttro.app.br/app`. No Google Cloud, autorize `https://www.lasttro.app.br/api/auth/google/callback` como URI de redirecionamento do cliente OAuth. Se o dominio sem `www` tambem for usado para login, autorize a URI equivalente dele.

### Google Agenda

No mesmo projeto Google Cloud usado pelo login, ative a **Google Calendar API** em APIs e servicos. Em Google Auth Platform > Acesso a dados, adicione o escopo `https://www.googleapis.com/auth/calendar.events.readonly`. O botao **Conectar Google Agenda** usa o cliente OAuth e a URI de retorno ja configurados para o login: `https://SEU_DOMINIO/api/auth/google/callback`. Se o app estiver em modo de teste, adicione o email que vai conectar em **Publico-alvo > Usuarios de teste**. A conexao le eventos do calendario principal; nao altera eventos na conta Google.

Para ver esses mesmos eventos no Calendario Samsung, adicione a conta Google no celular e ative a sincronizacao do Calendario. Eventos salvos somente na conta Samsung nao aparecem na API do Google.

5. O Railway vai usar `railway.json` e `package.json` para iniciar o app.

## Render

1. Suba este projeto para um repositorio no GitHub.
2. Entre em https://render.com e crie um **Blueprint** apontando para o repositorio.
3. O Render vai ler o arquivo `render.yaml`.
4. Depois do deploy, abra a URL gerada pelo Render.

O banco fica em JSON na pasta definida por `DATA_DIR`.

No plano gratuito do Render, discos persistentes nao sao aceitos. Por isso o `render.yaml` usa `DATA_DIR=data`, suficiente para testar o app remoto. Para uso real, o ideal e trocar depois para um banco externo ou um plano com disco persistente.

O acesso ao app e feito pelo botao **Entrar com Google**. Configure `GOOGLE_CLIENT_ID` e `GOOGLE_CLIENT_SECRET` e autorize a URI `https://SEU_DOMINIO/api/auth/google/callback` no cliente OAuth do Google Cloud.
