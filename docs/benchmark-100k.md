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
