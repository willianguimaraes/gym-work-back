# Changelog — Gym Work API

Versões publicadas na `main` (produção no Render). Formato baseado em
[Keep a Changelog](https://keepachangelog.com/pt-BR/1.1.0/).

## [1.1.0] — 2026-12-01

### Adicionado
- **Ponto de referência pessoal por medida** ("3 cm acima do umbigo"): tabela
  `measurement_references` (migration V7) e endpoints `GET /api/measurement-references` e
  `PUT /api/measurement-references/{type}`. Apagadas junto com a conta.
- **Fotos no Cloudflare R2**: com `R2_BUCKET` definido, as fotos ficam num bucket privado (AWS SDK
  v2) em vez do disco do Render, que é apagado a cada deploy. Sem bucket, continua o disco.
  Variáveis em `docs/DEPLOY.md`, passo 2.1.

### Alterado
- Token de acesso passa a valer **30 minutos** (antes 15), com menos renovações durante o treino.

> O R2 e o token de 30 min chegaram à `main` antes desta release (PR #3); a 1.1.0 junta as duas
> linhas e acrescenta as referências de medida.

## [1.0.0] — 2026-12-01

Primeira versão em produção (Etapas 1 a 9): autenticação, catálogo, planejamento, execução de
treino, progressão, avaliação física, relatórios, exportação para IA, dashboard e importação de
planejamento.

[1.1.0]: https://github.com/willianguimaraes/gym-work-back/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/willianguimaraes/gym-work-back/releases/tag/v1.0.0
