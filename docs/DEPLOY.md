# Deploy — Vercel (front) + Render (API) + Neon (banco)

Primeira versão em produção usando os planos gratuitos. O frontend chama `/api` no próprio domínio
do Vercel, que repassa para o Render: o cookie de sessão funciona sem CORS e o app não muda.

```
celular ──► gym-work-front.vercel.app ──/api/*──► gym-work-api.onrender.com ──► Neon (Postgres)
```

## O que esperar do plano gratuito

- **Render Free:** 512 MB e 0,1 vCPU. O serviço **dorme após 15 min sem acesso** e, ao acordar, o
  Spring Boot leva **cerca de 2 a 2,5 min** para subir (medido com os mesmos limites em Docker).
  O passo 6 mostra como manter acordado.
- **Fotos de evolução vão para o Cloudflare R2** (passo 2.1): o disco do Render Free é apagado a cada
  reinício ou deploy, então sem o R2 configurado as fotos se perdem.
- **Neon Free:** não expira e tem backup; o banco também "dorme" sem uso e acorda em poucos segundos.

## 1. Banco de dados — Neon

1. Crie uma conta em <https://neon.tech> e um projeto: **Postgres 17**, região **AWS US East 2 (Ohio)**
   e use a mesma região no Render, para menos latência.
2. Em **Connect**, desligue **Connection pooling** e copie os dados da conexão **direta**
   (host sem `-pooler`). O Flyway e o Hibernate funcionam melhor sem o PgBouncer.
3. Monte as variáveis (exemplo):
   - `DB_URL` = `jdbc:postgresql://ep-xxxx.us-east-2.aws.neon.tech/neondb?sslmode=require`
     (o Neon mostra `postgresql://usuario:senha@host/banco?...`: troque o começo por `jdbc:postgresql://`,
     tire `usuario:senha@` da URL e deixe só `sslmode=require` nos parâmetros)
   - `DB_USERNAME` = o usuário mostrado (ex.: `neondb_owner`)
   - `DB_PASSWORD` = a senha mostrada

As tabelas e o catálogo de exercícios são criados pelo Flyway no primeiro start da API.

## 2. E-mail — SMTP (recuperação de senha)

Qualquer SMTP serve. Exemplo com o **Brevo** (grátis, 300 e-mails/dia): crie a conta, valide o
remetente e gere uma chave SMTP em *SMTP & API*.

- `MAIL_HOST` = `smtp-relay.brevo.com`, `MAIL_PORT` = `587`
- `MAIL_USERNAME` = o login SMTP, `MAIL_PASSWORD` = a chave SMTP
- `MAIL_FROM` = `Gym Work <seu-remetente-validado@...>`

Sem e-mail configurado o app funciona; só a recuperação de senha falha ao enviar.

## 2.1 Fotos — Cloudflare R2

O R2 guarda as fotos fora do Render (grátis até 10 GB). O bucket é **privado**: a API lê os arquivos e
os entrega por URL assinada, então não precisa de acesso público, domínio nem CORS.

1. Em <https://dash.cloudflare.com>, abra **R2 Object Storage** e ative o plano (pede um cartão; o uso
   do app fica dentro da cota gratuita).
2. **Create bucket**, por exemplo `gym-work`. Em *Location*, use *Automatic* ou a dica
   **Eastern North America (ENAM)**. Deixe *Public access* desligado.
3. **Manage R2 API Tokens → Create API token**, com *Object Read & Write*, restrito a esse bucket e
   *TTL Forever*. Copie as chaves: a secreta só aparece uma vez.
4. Variáveis no Render:
   - `R2_BUCKET` = nome do bucket
   - `R2_ACCOUNT_ID` = Account ID (aparece na página do R2)
   - `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` = as chaves do token

Com `R2_BUCKET` preenchido, o log de start mostra `Fotos no bucket ...`. Se faltar alguma das outras
três, a API não sobe e o log diz qual configurar.

## 2.2 Notificações — chaves VAPID (aviso de fim do descanso)

O aviso de fim do descanso chega como notificação, com som e vibração, mesmo com o celular
bloqueado. O envio é assinado com um par de chaves VAPID, gerado uma vez. Sem as chaves, o app
funciona normalmente e só não oferece o aviso.

1. Gere o par (precisa do Node instalado). O comando só imprime no seu terminal:

   ```powershell
   node -e "const c=require('crypto');const k=c.generateKeyPairSync('ec',{namedCurve:'prime256v1'}).privateKey.export({format:'jwk'});console.log('VAPID_PUBLIC_KEY='+Buffer.concat([Buffer.from([4]),Buffer.from(k.x,'base64url'),Buffer.from(k.y,'base64url')]).toString('base64url'));console.log('VAPID_PRIVATE_KEY='+k.d)"
   ```

2. Variáveis no Render: `VAPID_PUBLIC_KEY` e `VAPID_PRIVATE_KEY` com os valores impressos. A
   privada é segredo: fica só no Render.
3. `VAPID_SUBJECT` é opcional. Sem ela, vale o `FRONTEND_URL`, que já começa com `https://`. A Apple
   recusa os avisos (`BadJwtToken`) se o subject não começar com `https://` ou `mailto:`.

Trocar as chaves depois desativa as notificações já ativadas: cada aparelho precisa ativar de novo
em **Mais → Perfil → Preferências**.

## 3. Segredos

Gere dois valores diferentes (PowerShell), um para `JWT_SECRET` e outro para `STORAGE_URL_SECRET`:

```powershell
$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

Guarde-os só no painel do Render. Trocar o `JWT_SECRET` depois desloga todo mundo.

## 4. API — Render

1. Em <https://render.com>, **New → Web Service** e conecte o repositório **gym-work-back**.
2. Configuração:
   - **Language/Runtime:** Docker (o `Dockerfile` da raiz é detectado)
   - **Branch:** `main` · **Region:** Ohio (US East), a mesma do Neon · **Instance type:** Free
   - **Health Check Path** (em *Advanced*): `/actuator/health/readiness`
3. **Environment Variables:**

   | Variável | Valor |
   | --- | --- |
   | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | do passo 1 |
   | `JWT_SECRET`, `STORAGE_URL_SECRET` | do passo 3 |
   | `FRONTEND_URL` | `https://gym-work-front.vercel.app` (vai nos links de redefinir senha) |
   | `CORS_ALLOWED_ORIGINS` | `https://gym-work-front.vercel.app` |
   | `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` | do passo 2 |
   | `R2_BUCKET`, `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` | do passo 2.1 |
   | `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY` | do passo 2.2 |

   Já vêm do `Dockerfile` e não precisam ser criadas: `SPRING_PROFILES_ACTIVE=prod`,
   `STORAGE_DIR=/data/photos`. A porta vem da `PORT` do Render.
4. **Create Web Service.** O primeiro build leva alguns minutos. Pronto quando o log mostrar
   `Started GymWorkApiApplication` e
   `https://<seu-servico>.onrender.com/actuator/health` responder `{"status":"UP"}`.
5. Anote a URL do serviço (ex.: `https://gym-work-api.onrender.com`).

Cada push na `main` faz um deploy novo (pode desligar em *Settings → Auto-Deploy*).

## 5. Frontend — Vercel

1. No `vercel.json` do frontend, a primeira regra de `rewrites` aponta `/api` para a URL do passo 4:

   ```json
   { "source": "/api/:path*", "destination": "https://gym-work-api.onrender.com/api/:path*" }
   ```

2. Em *Settings → Environment Variables* do projeto no Vercel, **não defina `VITE_API_URL`**
   (vazio = o app chama `/api` no próprio domínio).
3. Commit e push: o Vercel publica sozinho.

## 6. Manter a API acordada (opcional)

As 750 horas grátis por mês cobrem um serviço ligado o mês todo. Um agendador gratuito que acessa
a API a cada 10 minutos evita a espera de ~2 min ao abrir o app:

- <https://cron-job.org> (grátis): novo job `GET https://<seu-servico>.onrender.com/actuator/health`,
  a cada 10 minutos.

## 7. Conferir

1. `https://gym-work-front.vercel.app/login` abre (sem 404).
2. Criar a conta, montar ou importar um plano, registrar um treino e gerar um relatório.
3. "Esqueci minha senha" chega no e-mail com link para o domínio do Vercel.

## Limitações conhecidas desta versão

- **Fotos enviadas antes do R2** ficaram no disco do Render e já se perderam; as novas ficam no bucket.
- **Limite de tentativas** fica em memória: zera quando o serviço reinicia e vale para uma
  instância só. O IP vem do `X-Forwarded-For`; quem chamar a URL do Render direto pode forjar esse
  cabeçalho e contornar o limite por IP.
- Sem domínio próprio: as URLs são as de `vercel.app` e `onrender.com`.
