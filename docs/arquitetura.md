# Arquitetura proposta

## Plataforma e limites

Prioridade inicial: Android nativo, Kotlin, Compose, Room/SQLite, coroutines e serialização JSON. Base implementada e compilada com as versões compatíveis do ambiente, também usadas pelo app de referência. Não se afirma que sejam as versões mais recentes. App plenamente funcional sem servidor. Domínio puro não depende de Android; repositórios isolam armazenamento; adaptadores cuidam de localização e arquivos. Preferências locais separadas do domínio financeiro. Evitar camadas sem uso concreto.

## Modelo inicial

| Entidade | Conteúdo essencial |
| --- | --- |
| Space | ID estável, tipo Casa/Carro, nome, arquivamento |
| Category | ID, espaço, grupo, nome, categoria pai opcional, arquivamento |
| Vehicle | ID, apelido, arquivamento; sem placa obrigatória |
| PaymentMethod | ID, tipo, apelido, cor e final de cartão quando aplicável |
| Merchant | ID, nome exibido e chave de comparação; endereço opcional |
| Expense | ID, espaço, categoria, valor em centavos, moeda, ocorrência com offset, fuso quando disponível, pagamento opcional, estabelecimento/veículo opcionais, descrição |
| ExpenseLocation | Coordenadas opcionais e origem manual/GPS; sem localização inferida silenciosamente |
| FuelDetails | Despesa vinculada, volume decimal exato, hodômetro, combustível e tanque completo |
| ReportPreset | Filtros, métrica e agrupamento versionados |

Entidades mutáveis têm createdAt/updatedAt e identificadores gerados no dispositivo. Categoria, veículo e pagamento usados não devem ser apagados em cascata. Arquivamento preserva leitura e filtros históricos. Modelo de alteração/exclusão para sincronização será decidido antes de implementar o protocolo; IDs estáveis desde o início evitam amarrar dados a IDs locais do SQLite.

Uma compra pode futuramente conter itens de categorias diferentes. Até lá, uma despesa tem uma categoria; não oferecer rateio fictício. Se houver rateio, a soma das partes deve ser exatamente o valor total. Moedas diferentes nunca são somadas sem conversão explícita.

## JSON e migrações

Envelope proposto: format, schemaVersion, appVersion, exportedAt e data. data inclui espaços, categorias, veículos, pagamentos, estabelecimentos, despesas e preferências portáveis. Não exportar tokens, chaves, caminhos locais ou preferências exclusivas do dispositivo.

Formato tem evolução independente do schema Room. Definir schema e limites ao implementar, usando IDs estáveis, datas ISO 8601, moeda e inteiros para dinheiro. Validar tipos, IDs duplicados, relações, limites de tamanho, latitude/longitude e enums antes de gravar. Recusar versões futuras incompatíveis com mensagem útil; migrar versões antigas explicitamente.

MVP: restauração integral, com prévia das quantidades e confirmação da substituição, backup de segurança e transação única. Falha preserva o banco anterior. Não chamar restauração de mesclagem. Mesclagem futura precisa de política de IDs/conflitos e não pode duplicar importações. Arquivo sintaticamente válido ainda pode conter relações inválidas.

Exportar schema Room, implementar migrações explícitas e testar com bancos de versões anteriores. Nunca usar fallback destrutivo. Atualização normal não deve exigir exportação manual: JSON é recuperação e portabilidade adicionais.

## Consultas e gráficos

Um contrato compartilhado de filtros deve alimentar totais, séries, agrupamentos e detalhamento. Valores são derivados da mesma seleção, com política explícita de exclusão/estorno. Estabelecimentos usam IDs, não agrupamento ingênuo por texto ou coordenadas. Renomear não deve fragmentar relatórios; fusão de estabelecimentos exige prévia.

Relatórios usam tempo da ocorrência, não createdAt. Consultas devem definir fuso e intervalos. Testar fronteira de mês, compra retroativa, estabelecimento ausente e filtros vazios. Exportação CSV futura consome o mesmo contrato.

## Sincronização posterior

Não construir backend nesta etapa. Preparar limites de repositório e IDs independentes do banco. Antes de sincronizar: definir escopo da casa compartilhada, autenticação, autorização entre membros, criptografia em trânsito/repouso ou ponta a ponta conforme modelo de ameaça, revogação, exclusão, conflitos e retenção.

Desenho provável: fila de alterações e tombstones, tentativas idempotentes, retomada offline e indicação de estado. Relógio do dispositivo e “última escrita vence” não bastam para resolver toda colisão financeira. Preservar alterações conflitantes para revisão quando necessário. Versionar protocolo e testar dois dispositivos, exclusão concorrente, repetição de envio e reconexão. Nenhuma chave de servidor embutida no APK.

## Artefatos públicos

Usar fixtures inventadas sem endereços reais. Excluir banco, backups, anexos, logs sensíveis, arquivos de assinatura, local.properties e ambientes locais. Rever manifesto, permissões, backup Android e conteúdo do APK. Publicar licença e instruções de build antes de afirmar que o projeto é open source. Guardar chave de assinatura fora do Git; sua perda pode impedir atualizações compatíveis.

## Decisões da versão 0.1.0

O módulo core contém modelos serializáveis, dinheiro, filtros e backup. O app usa Compose e um LedgerStore com Room. Nesta primeira versão, a tabela ledger armazena um documento JSON validado como unidade transacional; a versão do documento é independente da versão Room. Esse desenho favorece integridade de restauração e desenvolvimento inicial, mas reescreve o documento em alterações e calcula relatórios em memória. Limite atual de backup: 20 MB. Antes de grandes históricos ou sincronização, migrar explicitamente para tabelas normalizadas, preservando os IDs e testando bancos existentes. Não adicionar sincronização diretamente sobre o blob.

Casa e Carro são enumerações estáveis neste MVP, não cadastros de múltiplas residências. Categorias, pagamentos, veículos e estabelecimentos têm IDs estáveis. createdAt é preservado nos lançamentos e updatedAt nas entidades editáveis. Não há tombstones nem protocolo de sincronização ainda.

O banco local usa a proteção de armazenamento privado do Android; não há criptografia adicional do banco. Arquivos JSON exportados e a cópia interna anterior à restauração não são criptografados. O app não pede permissão de internet e exclui backup/transferência automática pelo Android. O usuário pode exportar manualmente para um provedor de arquivos de sua escolha.

A versão 1 do JSON requer envelope e conjuntos completos. until é a última data inclusiva da interface, convertida a limite temporal exclusivo no dia seguinte. Cálculos e lista usam o fuso atual do dispositivo; o lançamento preserva offset e fuso de origem. Filtragem é compartilhada entre relatórios e histórico. Cadastros arquivados continuam nos relatórios históricos.

A chave de assinatura própria reside em private/, ignorado pelo Git. O APK de distribuição é release assinado; debug é somente para desenvolvimento. A chave não deve ser substituída em próximas versões. Fazer backup privado do diretório private/; a perda da chave impede atualizar instalações assinadas com ela.

Referências de compatibilidade consultadas: [AGP 8.9](https://developer.android.com/build/releases/agp-8-9-0-release-notes), [Room](https://developer.android.com/jetpack/androidx/releases/room), [Compose/Kotlin](https://developer.android.com/jetpack/androidx/releases/compose-kotlin) e [permissões de localização](https://developer.android.com/develop/sensors-and-location/location/permissions).
