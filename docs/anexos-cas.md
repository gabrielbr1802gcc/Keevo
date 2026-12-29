# Anexos documentais

A [gestão local após a RC.4](anexos-locais.md) detalha a fila manual prioritária,
o cache, as cópias offline e a recuperação do pareamento.

## Compatibilidade e protocolo

A extensão `/v1/datasets/{dataset}/attachments-v1` tem cursor e fila próprios.
A consulta autenticada de mudanças negocia a capacidade. HTTP 404/405 nessa
consulta significa que o servidor ainda não oferece anexos. Os originais e as
pendências do Android continuam locais.

Os agregados e mensagens financeiros da API v1 continuam idênticos. Clientes
antigos podem alterar ou excluir um lançamento sem precisar conhecer o módulo.
A exclusão financeira bloqueia o download, mas preserva metadados e objetos.
A falta de uma referência numa página jamais vira exclusão local. Uma remoção
explícita no módulo gera tombstone.

Room 6 acrescenta duas tabelas de anexos ao schema 5. A migração 5 → 6 não
altera o Ledger nem o journal financeiro. Os metadados dos anexos ficam fora
dos slots de restauração do Ledger e não são apagados ao restaurar o JSON.
Referências sem lançamento ativo ficam ocultas e seus arquivos são preservados.
O servidor usa SQLite 3, com migração transacional do schema 2. O binário
anterior precisa do schema que suporta. Consulte o
[runbook de rollback e recuperação](recuperacao-sync.md).

## Android

Abra um lançamento já salvo e toque no clipe. É possível tirar uma foto ou
escolher imagem/PDF de um provedor nativo. O Android recebe uma URI com acesso
restrito e copia os bytes originais para o diretório privado. Os arquivos não
passam por recompressão. A lista usa miniaturas reduzidas em memória. Para abrir
o original em outro app, Keevo concede leitura somente daquela URI, sob ação
explícita. O app não solicita acesso amplo a fotos, armazenamento ou câmera.
Quando o lançamento deixa de estar ativo, o app oculta seus anexos e preserva
os vínculos e originais para recuperação. O download e a restauração podem
substituir atomicamente uma cópia local corrompida com os bytes verificados.
[TakePicture](https://developer.android.com/reference/androidx/activity/result/contract/ActivityResultContracts.TakePicture) ·
[OpenDocument](https://developer.android.com/reference/androidx/activity/result/contract/ActivityResultContracts.OpenDocument) ·
[FileProvider](https://developer.android.com/reference/androidx/core/content/FileProvider)

A fila é derivada das referências persistidas. O WorkManager de anexos roda
separado do financeiro. O original anexado localmente fica disponível offline, mesmo quando o
servidor não suporta o módulo ou recusa a transferência. Pode-se solicitar
download ao tocar num anexo remoto. Em **Ajustes → Sincronização privada**,
a opção de Wi-Fi permite baixar automaticamente quando a rede selecionada é
Wi-Fi. O modo automático é desligado por padrão. Requisições manuais e uploads
seguem as redes autorizadas do Keevo, que incluem Wi-Fi, Ethernet e VPN.
O app não inicia conexões de anexos sem pareamento.

São aceitos JPEG, PNG, GIF, WebP, HEIF/HEIC e PDF até 20 MiB. O Keevo verifica
assinaturas básicas do arquivo e regras de tamanho e hash, sem prometer
validar o conteúdo inteiro de um documento. O nome nunca compõe o caminho
de armazenamento. Abra arquivos somente após escolher o app visualizador.
Transferências binárias interrompidas recomeçam do início.

## Backend e concorrência

Um serviço dedicado mantém seu próprio diretório privado de objetos CAS. O
SHA-256 dos bytes forma o caminho, prefixado pelos dois primeiros caracteres.
O SQLite guarda ID estável da referência e do lançamento, nome, MIME, hash,
tamanho, data, dispositivo de origem e estado do cursor. Os bytes ficam fora
do SQLite. Anexar duas vezes gera referências distintas ao mesmo objeto
verificado. O hash, sozinho, não autoriza consulta ou download.

1. `POST` registra metadados em estágio privado com permissão `c`. A referência
   fica invisível no cursor até o arquivo ser confirmado. A operação pode ser
   repetida pelo mesmo dispositivo com os mesmos metadados.
2. `PUT /{id}/object` recebe bytes em streaming a partir desse estágio. O
   servidor verifica tamanho, MIME básico e SHA-256. Revalida credencial,
   permissão e lançamento ativo dentro da transação. Instala o arquivo por
   ligação atômica e confirma o cursor após sincronizar arquivo e diretórios
   com o disco. Uma falha antes do commit pode deixar um objeto órfão e não
   publica uma referência incompleta.
3. `GET ?after=N` exige `r` e entrega até cem referências ou tombstones. As
   páginas retornam a versão atual de cada referência, por isso o cursor pode
   ter lacunas. O Android grava página e cursor na mesma transação.
4. `GET /{id}/object` exige `r`, referência confirmada, lançamento ativo e
   objeto íntegro. O Android confere tamanho e SHA-256 antes de instalar.
5. `DELETE /{id}?revision=1` exige `d` e deixa tombstone. Uma repetição continua
   idempotente. A permissão `u` não altera bytes já publicados. Substituir um
   arquivo significa criar uma referência nova e remover a anterior.

O servidor aceita até dois uploads e quatro downloads simultâneos por
processo e limita o recebimento de um arquivo a 60 segundos. Configure
`KEEVO_CAS_ROOT` em um caminho absoluto com modo `0700`. Sem essa variável,
a API financeira continua disponível e a extensão fica desativada.
`KEEVO_CAS_MAX_OBJECT_BYTES` reduz o teto de 20 MiB por objeto e
`KEEVO_CAS_MAX_BYTES` define a cota de objetos duráveis, com padrão de 1 GiB.
Arquivos temporários de uploads em andamento ocupam espaço adicional.
O banco admite até 10 mil registros de estágio, referências e tombstones.
Os temporários do CAS e os objetos publicados a partir deles têm acesso
restrito ao usuário do serviço. A verificação do objeto lê até seu tamanho
declarado mais um byte. A cota contabiliza arquivos nos caminhos canônicos
do CAS e recusa diretórios de fragmento que sejam links simbólicos.

Exclusão de referência, retenção e reconciliação não coletam objetos. A
remoção física futura precisará revalidar referências ativas, estágios
recuperáveis e gerações retidas, com isolamento contra publicações
concorrentes. Cotas esgotadas exigem revisão do operador.

## Backups e recuperação

O backend faz um snapshot SQLite compacto e grava um manifesto de hashes e
tamanhos de todos os objetos confirmados, incluindo tombstones. O diretório
`objects` do backup acumula objetos imutáveis verificados por hash e reutiliza
bytes já copiados. O verificador compara o manifesto com o banco e lê os
objetos. A retenção remove gerações expiradas, mantendo os objetos CAS
inclusive após expirar o manifesto que inicialmente os referenciava.

A recuperação isolada valida SQLite e CAS antes de publicar o candidato.
Em presença de objetos, a ferramenta cria um diretório CAS irmão novo. Estágios
não confirmados são removidos só da cópia recuperada, porque todos os
dispositivos da cópia são revogados. Os originais e as pendências dos
aparelhos não são modificados. O operador escolhe explicitamente o banco e o
CAS candidatos após aplicar a reconciliação. Veja os
[comandos de backup e recuperação](recuperacao-sync.md).

## Backup portátil

O Android exporta e restaura um ZIP versionado com `ledger.json`,
`manifest.json` e os objetos únicos do CAS. O JSON tradicional continua
financeiro. Veja [formato, limites e restauração offline](backup-completo.md).
