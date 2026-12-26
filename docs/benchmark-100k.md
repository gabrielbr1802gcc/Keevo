# Benchmark local de backup e recuperação com 100.000 lançamentos

## Perfil

O ensaio exercita a [ferramenta local SQLite/CAS](../server/tools/keevo_backup.py)
na revisão de manutenção `a7180ac`. O gerador cria um banco descartável no
schema 3 com exatamente 100.000 despesas domésticas em BRL, seed `5252`, datas
UTC em 2020, uma categoria e um método de pagamento sintéticos. O histórico
contém 100 lotes financeiros de 1.000 lançamentos e um lote de cadastros. Há
100 referências confirmadas para quatro objetos sintéticos de 256 KiB cada.
A preparação da fixture insere diretamente no SQLite, com metadados inertes
de dispositivo e recibo.

Cada rodada exporta um snapshot gerenciado, abre e verifica o snapshot,
consulta as referências CAS e importa o snapshot como candidato isolado de
recuperação. As quatro etapas chamam as mesmas funções que o comando de
manutenção usa. A consulta financeira adicional usa o SQLite para conferir
contagem e soma em centavos no candidato. Ao fim de cada rodada, o benchmark
compara todas as linhas de agregados e referências com a origem e verifica
os objetos recuperados por tamanho e hash. O candidato termina com zero
dispositivos ativos.

## Execução

Na raiz do clone, com Linux, Python 3.10 ou posterior com SQLite/JSON e as
ferramentas `timeout`, `taskset` e `prlimit` disponíveis:

```sh
cpu=$(python3 -I -S -c 'import os; print(min(os.sched_getaffinity(0)))')
timeout -k 3s 60s taskset -c "$cpu" \
  prlimit --cpu=45 --as=536870912 --fsize=268435456 --core=0 -- \
  python3 -B -E -S server/tools/benchmark_100k.py
```

A execução usa uma CPU lógica, 45 s de CPU, 60 s de tempo de parede antes
do sinal de encerramento, 512 MiB de espaço de endereçamento e 256 MiB por
arquivo. O banco de origem, o snapshot e o candidato coexistem em uma única
rodada. Reserve cerca de 600 MiB em `/tmp` para o perfil registrado. As rodadas
usam diretórios privados novos e os arquivos são descartados ao fim. O
benchmark usa um aquecimento descartado e três repetições medidas, sempre
com a mesma origem. A geração da fixture e as comparações finais de linhas
ficam fora dos tempos por operação.

## Resultados observados

Linux `7.3.8-200.fc44.x86_64`, Intel Core i5-11400H, CPU lógica 0 entre 12
disponíveis, Python 3.14.10 e SQLite 3.51.2. Os dados temporários ficaram em
`/tmp` sobre `tmpfs`. O SQLite de origem e o snapshot tinham 166.363.136 bytes
cada. Os quatro objetos CAS somavam 1.048.576 bytes. Pico de RSS do processo
de benchmark de 30.196 KiB (29,5 MiB), incluindo a geração. Todas as rodadas
preservaram os 100.000 lançamentos, 5.005.954.192 centavos e as 100 referências.

| Operação | Parede mínima (ms) | Parede mediana (ms) | Parede máxima (ms) | CPU mediana (ms) |
| --- | ---: | ---: | ---: | ---: |
| Exportar snapshot, manifesto e objetos | 170,809 | 171,812 | 176,458 | 171,263 |
| Abrir e verificar snapshot, manifesto e objetos | 84,466 | 85,554 | 85,768 | 84,840 |
| Consultar referências CAS | 0,440 | 0,443 | 0,460 | 0,000 |
| Importar como candidato isolado e reconciliar | 250,487 | 251,840 | 270,228 | 251,314 |
| Consultar contagem e soma no candidato | 131,834 | 131,940 | 133,402 | 131,799 |

A coluna de CPU registrou zero na mediana da consulta CAS. Use o tempo de
parede para essa operação curta. Os tempos refletem cache aquecido e arquivos
em memória. O pico de RSS mede o processo e exclui as páginas de `tmpfs`.
O perfil cobre a manutenção SQLite/CAS local, com uma origem sem escritas
concorrentes. As latências de armazenamento físico, Room, interface Android,
API de sincronização e ZIP portátil ficam fora dessa medição. O ZIP e o JSON
financeiro compartilham o limite de 20 MiB para `ledger.json`.

Os 12 testes locais da ferramenta de manutenção também passaram:

```sh
timeout -k 3s 30s prlimit --cpu=20 --as=536870912 --fsize=134217728 --core=0 -- \
  python3 -B -E -S -m unittest discover -s server/tools -v
```

## Auditoria 06-performance

A recuperação foi a operação mais demorada no benchmark anterior. Ela copia o
SQLite e valida integralmente o banco antes e depois da reconciliação. Essas
verificações foram mantidas. Para medir o custo do CAS, o mesmo benchmark foi
repetido com 1 MiB e 80 MiB de originais únicos, usando quatro objetos de
256 KiB ou 20 MiB cada. Os dois perfis preservaram os 100.000 lançamentos,
5.005.954.192 centavos, 100 vínculos e quatro objetos por rodada. Os
candidatos terminaram com zero dispositivos ativos.

| Mediana de parede (ms) | 1 MiB antes | 1 MiB depois | 80 MiB antes | 80 MiB depois |
| --- | ---: | ---: | ---: | ---: |
| Exportar snapshot e objetos | 169,571 | 168,425 | 296,200 | 242,661 |
| Abrir e verificar snapshot e objetos | 84,377 | 83,875 | 134,010 | 133,999 |
| Consultar referências CAS | 0,454 | 0,451 | 0,497 | 0,497 |
| Preparar candidato isolado | 245,260 | 241,176 | 423,805 | 314,166 |
| Consultar contagem e centavos | 130,040 | 129,677 | 131,245 | 130,194 |

O ganho observado com 80 MiB foi de 18% na exportação e 26% na recuperação.
Quando o CAS de destino está vazio, as leituras dos originais e das cópias
somavam três vezes o tamanho dos objetos na exportação e quatro vezes na
recuperação. Agora as duas operações leem duas vezes esse volume, uma para
copiar e outra para verificar por SHA-256 o temporário sincronizado. O link
físico publica o mesmo arquivo verificado. Se o objeto já existir ou outra
cópia publicar primeiro, o arquivo presente no destino passa pela verificação
completa. A recuperação confere o manifesto antes de alterar o candidato e
verifica os objetos durante a cópia, antes de publicar o SQLite. A consulta
financeira lê os lançamentos para extrair e somar os centavos do JSON. Ela é
uma etapa de conferência do benchmark, posterior à recuperação.

### Recursos e limites de escala

- O pico de RSS ficou entre 30.480 e 30.616 KiB nos quatro ensaios. O CAS
  é processado em blocos de até 128 KiB. Esse RSS inclui o gerador e exclui
  os arquivos em `tmpfs`. As leituras descritas acima são volumes lógicos do
  CAS. As medições usaram cache aquecido e `tmpfs`, com a origem sem escritas
  concorrentes.
- Cada SQLite ocupou 166.363.136 bytes. Origem, snapshot e candidato, com
  seus respectivos conjuntos CAS, somaram cerca de 479 MiB no perfil de
  1 MiB e 716 MiB no de 80 MiB. Reserve espaço adicional para manifestos,
  metadados do sistema de arquivos e journals. Na operação real, a exportação
  acrescenta um SQLite inteiro por geração e só copia objetos ausentes no CAS
  de backup. A recuperação precisa de espaço para outro SQLite e um CAS
  isolado. A retenção remove snapshots expirados e seus manifestos. O CAS
  acumula objetos de gerações anteriores.
- A manutenção aceita até 10 mil referências, 20 MiB por objeto e 1 MiB por
  manifesto. O limite de 60 s se aplica à cópia SQLite, e as verificações e
  cópias CAS acrescentam tempo. O ensaio cobre quatro objetos únicos. Seus
  resultados deixam em aberto a latência com milhares de objetos, WAL ativo
  e armazenamento físico.
- No fluxo Android revisado por leitura de código, o seletor pode usar
  arquivos locais. Exportar lê o Ledger do Room e os originais do CAS local.
  Restaurar em instalação sem pareamento instala os originais e grava Ledger
  e vínculos numa transação local. O agendamento de sync retorna cedo quando
  a instalação não tem sessão. A cópia de preparo fica em armazenamento
  privado. A prévia exige espaço para o ZIP recebido mais os originais únicos
  expandidos, além dos dados existentes. A exportação prepara um ZIP local
  antes de copiar para o destino. Os anexos usam blocos de 64 KiB e o manifesto
  e o JSON financeiro são materializados em memória. O ZIP admite até 2 GiB
  de originais, e o JSON financeiro tem limite independente de 20 MiB. Com
  100 mil despesas, esse limite permitiria em média menos de 210 bytes por
  despesa, antes de descontar o envelope e os cadastros. A capacidade de
  exportação portátil, a latência e o RSS de Room, da interface e do ZIP em
  aparelho ficam fora do perfil medido. [Limites do ZIP](backup-completo.md)

### Reprodução

Rodado com Python 3.14.10, SQLite 3.51.2 e uma CPU lógica do i5-11400H.
A comparação usou o mesmo gerador com a revisão anterior do utilitário e
com a versão corrigida. Houve um aquecimento e três repetições por execução.
Reserve cerca de 850 MiB livres em `/tmp` para o perfil maior. Os 13 testes
Python passaram com o comando de testes acima, incluindo a disputa pelo nome
do objeto e a limpeza da tentativa de recuperação com conteúdo corrompido.

```sh
scratch=$(mktemp -d /tmp/keevo-performance-baseline.XXXXXX)
trap 'rm -rf -- "$scratch"' EXIT
git show c53649e:server/tools/keevo_backup.py > "$scratch/keevo_backup.py"
cp server/tools/benchmark_100k.py "$scratch/benchmark_100k.py"
cpu=$(python3 -I -S -c 'import os; print(min(os.sched_getaffinity(0)))')
for profile in 256 20480; do
  for benchmark in "$scratch/benchmark_100k.py" server/tools/benchmark_100k.py; do
    timeout -k 3s 60s taskset -c "$cpu" \
      prlimit --cpu=45 --as=536870912 --fsize=268435456 --core=0 -- \
      python3 -B -E -S "$benchmark" --object-kib "$profile" || exit
  done
done
```
