# Backup e recuperação do servidor Keevo

O operador executa `server/tools/keevo_backup.py` localmente com Python 3 e
SQLite da biblioteca padrão. Trabalhe em diretórios privados com modo
`0700`. Snapshots contêm histórico financeiro, identificadores e hashes de
credenciais. Restrinja acesso e mantenha as cópias externas criptografadas.
O script reporta schema, cursor e contagem de aparelhos ativos.

## Backup e retenção

```sh
umask 077
install -d -m 700 ./snapshots ./isolado
python3 server/tools/keevo_backup.py backup ./sync.sqlite ./snapshots
python3 server/tools/keevo_backup.py verify ./snapshots/SNAPSHOT.sqlite --target-schema 3
python3 server/tools/keevo_backup.py retention ./snapshots --daily 7 --weekly 4 --monthly 12
```

O backup faz uma cópia online consistente pela API SQLite, incluindo gravações
já confirmadas no WAL. Verifica integridade, chaves estrangeiras, esquema, cursores
e recibos. Finaliza um arquivo autônomo com modo `0600` e publica com operação
atômica que falha se o caminho final existir. Há um limite de 60 segundos para
a etapa de cópia. Verificação amplia o tempo total em bancos grandes.
[API de backup do SQLite](https://www.sqlite.org/backup.html) ·
[Verificações do SQLite](https://www.sqlite.org/pragma.html#pragma_integrity_check)

A retenção combina o snapshot mais recente por dia UTC, semana ISO e mês,
limitado à quantidade de períodos distintos configurada em cada faixa. O
snapshot mais recente é sempre mantido. A listagem considera os nomes gerados
pela ferramenta. Revise o plano antes de acrescentar `--apply`. A aplicação
verifica os snapshots mantidos antes de remover os expirados. Execute uma
rotina de retenção por diretório a cada vez.

`--target-schema 1` aceita apenas o schema 1. `--target-schema 2` aceita 2
diretamente e identifica 1 como apto para atualização. `--target-schema 3`
aceita a extensão CAS e identifica schemas anteriores como aptos para atualização. A ferramenta verifica
estrutura, continuidade e referências do SQLite. Os testes de domínio do
backend continuam necessários para verificar o conteúdo financeiro.

### Snapshots com anexos

Passe `--cas-root ./cas` ao comando `backup` quando o servidor tiver anexos.
Os objetos são copiados incrementalmente para `./snapshots/objects`. Cada
snapshot do schema 3 recebe um manifesto de até 1 MiB com hash e tamanho
dos objetos confirmados. Preserve o nome gerado e o manifesto ao mover
uma geração. A verificação, a recuperação e a retenção exigem o manifesto
de uma geração com nome gerenciado, inclusive quando a lista de objetos
está vazia. `verify`, `rehearse` e `prepare-recovery` buscam os objetos em
`objects` ao lado do snapshot. Para outra origem privada, passe
`--cas-root DIRETORIO`. A retenção preserva os objetos CAS.

## Ensaio isolado e atualização

```sh
python3 server/tools/keevo_backup.py rehearse ./snapshots/SNAPSHOT.sqlite --target-schema 3
python3 server/tools/keevo_backup.py prepare-recovery ./snapshots/SNAPSHOT.sqlite ./isolado/candidato.sqlite --target-schema 3
```

`rehearse` cria uma cópia temporária privada, simula a recuperação e a remove
ao terminar. `prepare-recovery` deixa uma cópia candidata somente em **um
caminho novo**, para inspeção manual. Quando há anexos confirmados, o candidato recebe um CAS
separado em `candidato.sqlite.objects`. Na ativação autorizada, configure
`KEEVO_CAS_ROOT` para esse diretório. As duas operações trocam a identidade do
conjunto, revogam todos os dispositivos e removem convites na cópia. Preservam
lotes, registros, cursores e recibos. Use `--cas-root ./isolado/candidato.sqlite.objects`
ao verificar o candidato com anexos. A publicação recusa um destino com
arquivos auxiliares SQLite existentes e limpa os auxiliares criados pela
tentativa se ocorrer um erro. Um encerramento abrupto do processo pode deixar
um diretório ou manifesto parcial para inspeção. O utilitário deixa a API
desligada e preserva arquivos preexistentes.

Para atualizar, ensaie primeiro em uma cópia isolada. Rode o binário pretendido
contra o caminho isolado para verificar a abertura e eventual migração, com
saída de manutenção mantida privada. Em uma janela de atualização autorizada,
pare o serviço, confirme que os clientes ficaram offline e tire um novo
snapshot antes de abrir o banco ativo com o binário novo. Se o binário anterior
aceitar o mesmo schema e as operações registradas continuarem válidas, pode
voltar ao binário anterior com o banco atual e o serviço ainda parado. Um
rollback que exige outro schema ou um snapshot anterior segue a reconciliação
abaixo.

## Reconciliação após restauração

1. Isole o serviço e pare as tentativas dos aparelhos. Em cada aparelho,
   exporte um backup local e registre o estado e a quantidade de alterações
   pendentes. O JSON guarda o histórico local ativo. O UUID do envio, o cursor
   e a lista de exclusões pendentes ficam no journal do aparelho e não fazem
   parte do JSON. Preserve a instalação e confira também o que falta excluir
   antes de desvincular.
2. Guarde o último banco íntegro e seus backups. Escolha um snapshot e verifique
   o schema para o binário que será usado. Prepare um candidato separado com
   identidade nova e credenciais anteriores inativas. Confirme o histórico
   recuperado em ambiente isolado. Guarde o snapshot original e mantenha o
   banco substituído para reconciliação.
3. Com o serviço parado, o operador aponta a implantação para o candidato
   revisado. Somente depois libera acesso. Credenciais antigas falham, mesmo se
   um cursor anterior coincidir numericamente com o novo. Emita novos
   convites com as permissões necessárias.
4. Depois de conferir os backups locais, desvincule e entre no conjunto
   existente em cada aparelho autorizado. A primeira réplica substitui o
   histórico ativo e grava o estado local anterior no slot de recuperação.
   Confira diferenças por lançamento antes de reenviar. Reaplique criações,
   edições e exclusões deliberadamente após verificar as revisões. Evite usar
   **Publicar em servidor vazio** nesse conjunto.
5. Verifique sincronização entre os aparelhos, totais e versões das pendências
   antes de descartar cópias de segurança. O procedimento exige decisão
   humana para diferenças financeiras.

A ferramenta não promove o candidato, altera o servidor ativo ou reconcilia
clientes automaticamente. O procedimento de reconciliação também é necessário
se um snapshot antigo for usado para recuperar um servidor com o mesmo schema.
