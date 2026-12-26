# Proposta de anexos documentais

Esta proposta é para uma etapa futura. A branch atual não cria tabelas de anexos,
endpoints, permissões no Android ou armazenamento de objetos.

## Identidade e persistência

O SQLite guardará referências entre um lançamento, seu conjunto de dados e o
objeto, com tamanho validado, tipo declarado e nome de exibição opcional. O ID do
objeto será o SHA-256 dos bytes originais, em hexadecimal. A referência a um
anexo terá ID próprio para permitir que o mesmo arquivo apareça em lançamentos
diferentes. Nome de exibição e metadados são privados e ficam fora do caminho no
disco. Alterar um arquivo cria outro objeto e uma nova revisão da referência.

Os bytes ficam em um diretório privado de objetos, separado do SQLite, com
diretórios prefixados por partes do hash. O armazenamento é imutável. Arquivos
iguais no mesmo conjunto reaproveitam um objeto verificado. Deduplicação entre
conjuntos fica fora do escopo inicial para evitar um canal de descoberta de
conteúdo. O hash identifica o conteúdo e permite verificar integridade. O acesso
depende da sessão, da referência autorizada e das permissões do servidor.

## Transferência

1. O Android copia a origem selecionada para armazenamento privado com limite de
   tamanho e calcula o hash em streaming. Uma fila de anexos independente controla
   progresso, tentativas e cancelamento. O lançamento permanece disponível offline.
2. O servidor valida o dispositivo, o escopo, a autorização, o limite por objeto e a
   cota. Recebe os bytes em um arquivo temporário no mesmo sistema de arquivos.
   Valida tamanho e SHA-256 antes da instalação atômica. O arquivo e o diretório
   precisam ser persistidos antes de confirmar disponibilidade. Envios repetidos
   do mesmo objeto são idempotentes. A autorização deve ser revalidada antes de
   confirmar uma referência, inclusive após um envio longo.
3. A transação SQLite publica a referência somente para um objeto durável e
   verificado. Uma queda entre gravar o arquivo e publicar a referência pode
   deixar um órfão temporário. Essa ordem impede publicar uma referência para
   bytes incompletos. A sincronização do lançamento financeiro independe da
   transferência do conteúdo binário.
4. O download é sob demanda, após validar permissão de leitura e uma referência
   visível no conjunto. Um hash conhecido sozinho não autoriza nem revela a
   existência do objeto. O Android verifica tamanho e hash antes de mover o
   arquivo para o cache privado. Remover uma cópia do cache não exclui o anexo.

As rotas binárias terão limites próprios de tempo, concorrência e volume. Os
bytes ficam fora das mensagens JSON da API financeira v1. Retomadas por intervalo
só entram quando a API puder vincular cada parte ao mesmo objeto imutável e
verificar o resultado integral. A abertura de conteúdo não confiável deve usar
uma ação explícita, com um URI temporário e as permissões mínimas necessárias.

## Backups e recuperação

Uma geração de backup consiste em um snapshot SQLite consistente e um manifesto
com tamanho e hash de cada objeto que ele referencia. Os objetos imutáveis podem
ser copiados incrementalmente por hash, com retenção dos objetos usados por cada
geração. Verificar o manifesto e os bytes antes de promover uma restauração.
Após restaurar um cursor antigo, aplicar a política de reconciliação da
sincronização antes de reativar clientes. O backup JSON atual continua financeiro.
A portabilidade futura dos anexos precisa de um formato próprio com manifesto e
verificação de integridade.

## Coleta de objetos e testes prévios

Excluir uma referência por revisão deixa o objeto elegível para coleta somente
quando nenhuma referência ativa, envio incompleto recuperável ou geração de
backup retida ainda o proteger. Uma varredura marca candidatos com período de
carência. Antes de mover um objeto para quarentena, a coleta deve revalidar as
referências sob a mesma coordenação usada na publicação de novas referências.
Finalizar a remoção em processo repetível que sobreviva a reinício. Tratar
temporários antigos separadamente. A elegibilidade exige a revalidação das
referências, além da idade do arquivo.

Antes da implantação, testar escrita interrompida, conteúdo corrompido,
duplicação de envios, downloads revogados, perda de rede, corridas entre
referência e coleta, quotas e restauração de várias gerações. Usar dados
sintéticos e manter nomes de arquivos e hashes reais fora dos logs.
