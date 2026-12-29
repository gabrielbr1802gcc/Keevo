# Keevo — instruções de trabalho

Nome definido pelo usuário. App pessoal open source de despesas da casa e do carro, inspirado na riqueza dos registros do Drivvo, com identidade própria e modo escuro. Interface em português brasileiro, README em inglês, demais documentos em português; identificadores de código em inglês.

## Escopo desta entrega

A entrega RC.5 parte de `064b8fc` e autoriza integração por fast-forward,
tag e pré-release após validação e auditoria. Preservar as versões anteriores.
Não acessar produção. Filas manuais usam Room 7 e os controles de acesso
existentes. A limpeza exige comprovação atual do objeto remoto e proteção de
vínculos, pendências, rascunhos e recuperação. O perfil de conexão é privado,
voluntário e separado do ZIP. Nunca incluir segredos no perfil. A substituição
de aparelho é exclusiva da CLI por UUID e confirmação explícita.

## Histórico da RC.4

Etapa atual: RC.4, sobre a integração CAS de `63a1201`.
Preservar a interface e as proporções dos formulários. Mais opções abre na
mesma tela uma vez por rascunho e mantém seu estado ao retornar do seletor
ou da câmera. Observações e anexos ficam nessa seção em todas as categorias
de despesa. O check do cabeçalho continua sendo a única ação de salvar.
Descontos históricos ficam no domínio e são preservados na edição.

Publicar somente após testes, migração e revisão de OPSEC. O backend em
produção está fora do escopo. Manter Room 7, SQLite 3, API financeira v1,
JSON 1–4 e ZIP completo. Anexos temporários são privados, ficam fora do
backup e das filas até a confirmação da transação do lançamento.

Preservar as releases existentes, `app.keevo` e a variante `app.keevo.dev`.
Trabalhar na branch da RC.4 e em ambientes de teste isolados. Fazer
fast-forward da `main` apenas com a ancestralidade revisada e validada.
Preservar as branches anteriores, as releases e o Debian de produção.
O diagnóstico detalhado é opcional e sua visibilidade pertence ao aparelho.
A extensão CAS preserva a API financeira v1. Arquivos originais
ficam fora do SQLite. Ferramentas de recuperação só produzem candidatos
separados, com reconciliação explícita antes de servir clientes. A retenção
de snapshots não remove objetos CAS.

O ZIP portátil valida manifestos, caminhos, limites, hashes e referências
antes da prévia. Originais verificados ficam no CAS e o Ledger e seus vínculos
entram em vigor em uma transação. O JSON financeiro continua independente.

O app Android e a distribuição instalável já existem. Consulte docs/estado.md para verificações e limitações reais. A exportação CSV permanece futura. A sincronização desta branch continua em validação para implantação privada. Importação CSV do Drivvo é parte da 0.2.0. Não confundir planejamento com funcionalidade entregue.

## Antes de implementar

Ler [produto](docs/produto.md), [arquitetura](docs/arquitetura.md), [etapas](docs/etapas.md) e o índice [skills.md](skills.md). Consultar somente a skill relevante à tarefa. Registrar decisões novas e suas consequências. Não alterar outros projetos da pasta de trabalho.

Android nativo com Kotlin, Compose e Room é a proposta inicial, coerente com o app de faltas existente. Confirmar a viabilidade técnica no início da implementação; não adicionar backend, login ou dependência de rede ao caminho principal. Consultar documentação oficial atual ao selecionar versões e APIs. Não fixar versões por memória nem instalar ferramentas globalmente sem necessidade.

## Referência visual

A referência consultada foi o tema Android de `../appF/android/app/src/main/java/br/com/appf/ui/Theme.kt`. Referência estética apenas: fundo #121117, superfície #1D1B23, texto #F0EDF5, primária #B8B2FF, secundária #6ED7B5 e erro #FFB3B8. Não depender desse arquivo em build, copiar dados acadêmicos ou reutilizar regras de frequência.

Usar tema escuro por padrão, cartões arredondados, hierarquia clara e navegação de uma mão. Oferecer escolha de tema nas configurações. Preservar contraste, tamanho de fonte do sistema, descrições acessíveis e alvos de toque adequados. Cor de pagamento sempre acompanhada por nome/ícone.

## Invariantes

- Despesas e Carro são espaços separados; HOME permanece como valor serializado para compatibilidade. Visão conjunta exige seleção explícita.
- Dinheiro em unidades mínimas inteiras (centavos), moeda explícita e arredondamento documentado. Nunca usar ponto flutuante binário para dinheiro.
- Compra e pagamento não são duas despesas: cartão e futura fatura não podem duplicar totais.
- Data da compra é editável e distinta da data de criação do registro. Preservar fuso/offset.
- Localização é opcional, pontual e iniciada pelo usuário. Recusa de permissão não impede salvar.
- Cartões guardam apenas apelido e últimos quatro dígitos. Nunca número completo, CVV ou credenciais bancárias.
- Backups JSON têm versão, validação e restauração transacional. Nunca apagar dados por falha de migração ou importação.
- Atualizações preservam banco e identificador do app. Assinatura estável é necessária para atualizar APK sem desinstalar.
- Dados financeiros reais, backups, coordenadas, endereços, chaves e identificadores pessoais ficam fora do Git, logs e exemplos públicos.

## Implementação e validação

Separar domínio, persistência, interface e adaptadores de plataforma. Preferir entregas verticais utilizáveis; evitar infraestrutura especulativa. Cada etapa deve atualizar a documentação com estado real e comandos realmente executados.

Testar somas e arredondamento, filtros de período, exclusão/estorno, ausência de dupla contagem, migrações e backup/restauração. Usar somente dados sintéticos. Verificar manualmente criação, edição, exclusão, reinício offline e permissões negadas. Testes de interface cosmética só quando houver risco concreto.

## Publicação futura

O usuário pediu publicação no GitHub após o app ficar utilizável. Preparar código, licença escolhida, README curto, artefato instalável e revisão do conteúdo público. Não incluir documentos privados nem arquivos de outros projetos. Preferir metadados de autoria sem e-mail pessoal exposto; não inventar identidade. O nome é Keevo e a licença escolhida pelo usuário é GPL-3.0-only. O usuário solicitou um repositório open source público: não presumir que open source autoriza divulgar informações pessoais. Não solicitar aprovação repetida para ações já autorizadas; resolver apenas decisões que realmente faltarem.

Descrição sugerida: “Meu app de gastos da casa e do carro, offline e sem complicação.”

## Regras da versão 0.2.0

O + central abre tipos separados: Casa, Abastecimento, Serviços, Alimentação, Outras e Lembrete. Não reintroduzir o formulário monolítico. Dados de localização, observações e cadastros auxiliares ficam em Mais detalhes. Veículo e data/hora continuam editáveis no topo.

Preço/litro, litros e total usam BigDecimal; os dois últimos campos editados calculam o terceiro. Valores monetários são arredondados HALF_UP para centavos, volume/preço para 3 casas. Fontes ampliadas e telas estreitas recebem layout alternativo.

Médias são calculadas em intervalos fechados entre dois tanques completos, somando parciais posteriores ao primeiro. Falta de hodômetro, leitura regressiva e abastecimento omitido quebram o intervalo. Não projetar km atual a partir de médias.

O usuário rejeitou marcações sobre pneus no abastecimento. Manter apenas lembrete ocasional de calibragem (30 dias por padrão, editável/desativável). Avisos de lembretes são opt-in e genéricos na tela bloqueada.

Importação CSV nunca substitui o banco: prévia, revisão de formato/colunas/unidades, confirmação e acréscimo transacional. Não inferir pagamento ausente como dinheiro/cartão. Arquivos pessoais nunca entram no Git. Migração do JSON 1 para 2 preserva registros e IDs; backups 2 não são destinados ao app antigo.

## Evolução automotiva aprovada (0.3.0)

Estas regras substituem decisões incompatíveis das versões anteriores:

- Cadastro/edição/arquivamento de veículos e motoristas exclusivamente em Configurações. Formulários e importadores apenas selecionam existentes ou encaminham à gestão, preservando rascunhos quando possível.
- Veículo ativo persistente delimita histórico, relatórios, lembretes e novos formulários; múltiplos veículos só por escolha explícita. Não inventar atributos de veículos antigos.
- Catálogos editáveis de combustíveis/unidades, procedimentos, motivos e estabelecimentos. Nunca misturar unidades/combustíveis incompatíveis nas médias.
- Manutenção com múltiplos procedimentos é um único evento financeiro. Soma dos itens deve bater com o total; relatórios por procedimento distribuem esse total sem duplicação.
- Histórico automotivo compacto por mês com timeline e indicadores de domínio compartilhados. Métricas desconhecidas ficam ausentes; nada de estimativas de autonomia ou hodômetro.
- Importação JSON do Drivvo exclusivamente por arquivos locais, distinta do backup Keevo: mapeamento de veículos existentes, prévia, conflitos/duplicatas, origem estável e confirmação transacional. Nenhum login/API/scraping.
- References/ (incluindo refs/, PDFs, ZIPs, esquema e JSONs reais) é privado, ignorado e nunca incluído em artefatos. Não modificar originais nem imprimir registros pessoais em logs, testes ou documentação.
- Preservar os dados dos schemas 1/2, IDs, filtros, preferências, lembretes, app.keevo e assinatura. Expansão do JSON não exige alterar a tabela Room sem mudança física.
- Manter README em inglês e UI em português. A publicação 0.3.0 foi autorizada pelo usuário, condicionada à revisão de privacidade do código e do APK. Novas publicações continuam dependentes de autorização.

Os JSONs reais em References/ são exclusivamente materiais privados de estudo semântico. Não importar esses arquivos no banco de desenvolvimento nem produzir fixtures/snapshots com seus valores. Validação temporária pode ocorrer em memória, fora do repositório, com saída agregada.

## Refinamento de UX 0.3.1

Estas decisões substituem a organização anterior dos formulários e headers:

- O tipo escolhido no hub é fixo durante o lançamento. Não oferecer abas ou troca de tipo dentro do formulário.
- Lançamentos e lembretes salvam pelo check acessível “Salvar” no header, usando uma única rotina de validação/persistência. Bloquear submissões repetidas, preservar rascunho em erros e confirmar descarte de alterações.
- Abastecimento usa Switch booleano de tanque cheio, desligado inicialmente (parcial), restaurado na edição; não usar estado nulo/chips concorrentes. Cálculo decimal dos três campos permanece sem texto explicativo permanente.
- Hodômetro tem placeholder e ícone, sem preencher automaticamente a leitura atual; a referência é a leitura anterior ao instante do lançamento, excluindo o registro editado e respeitando veículo/unidade/fuso.
- Motorista e pagamento ficam em uma linha no formulário automotivo. Nome completo permanece no domínio/menu; nomes compactos iguais precisam de desambiguação. Cartão só apresenta últimos quatro dígitos. Uma única seção Mais opções.
- Card do veículo mostra marca cadastrada (ou identificação existente) e dados conhecidos; usa símbolos locais genéricos quando não houver logotipo redistribuível. Clique abre diretamente a mesma página Veículos das Configurações, onde se escolhe o ativo e se gerenciam cadastros.
- Configurações e subpáginas têm header próprio com título/voltar, sem card, contexto ou ações do histórico. A lupa do histórico abre busca temporária; ocultar valores permanece apenas nas preferências.
- Pesquisa é local, tolerante a acentos/caixa e intersecta a seleção normal de contexto, veículo e filtros. Reutilizar timeline e indicadores; não criar histórico paralelo.
- Importação mantém originais privados. Frações de centavo externas são normalizadas HALF_UP e sinalizadas na prévia, preservando o total original nos metadados. Derivação elegível usa o total monetário normalizado, nunca divisão por zero ou regra universal.
- Usuário autorizou commit, push e release 0.3.1 após testes e revisão de privacidade do código/APK. Nenhuma referência, registro real, backup, banco ou segredo pode ser publicado.

## Refinamento contextual 0.3.2

- Combustíveis de novos abastecimentos vêm exclusivamente de fuelIds do veículo, excluindo arquivados. Cadastro antigo sem configuração exige seleção explícita em Configurações → Veículos; não inferir lista universal ou configuração por apelido. Combustível histórico incompatível continua legível e preservado na edição, sem virar opção de novos lançamentos.
- Novos abastecimentos reaproveitam combustível compatível, motorista ativo e posto do abastecimento anterior do mesmo veículo, ordenado pela data do evento. Trocar veículo atualiza padrões contextuais, preservando escolhas manuais válidas. Nenhum dado existente é atualizado por esse preenchimento.
- Não mostrar desconto no abastecimento. Manter discountCents e metadados históricos ao editar, importar e fazer backup.
- Pagamento é opcional. Reutilizar o marcador unknown-import com PaymentType.UNKNOWN para ausência, sem migração ou exclusão. Exibir Não informado no campo/histórico, omitir ausência do menu de opções e oferecer limpar. Não confundir métodos importados de nome conhecido com ausência só por terem tipo UNKNOWN.
- Postos e estabelecimentos usam a mesma tela dedicada, com pesquisa, uso mais recente, seleção e cadastro no próprio fluxo. Reutilizar MerchantEditor e identidade composta existente; filiais distintas não são fundidas apenas pelo nome. ID selecionado tem precedência na persistência.
- Relatórios priorizam Mês/Ano/Total, com navegação compacta. Derivar datas sobre os filtros de contexto/itens existentes, sem alterar silenciosamente o período do histórico. Períodos personalizados continuam disponíveis em seção recolhida dos filtros, e presets antigos permanecem utilizáveis. Manter gráficos e métricas existentes.
- Entrega atual autoriza commit e push na branch existente após testes e revisão de privacidade. Não alterar versão ou publicar nova release sem pedido específico. References permanece privada, inclusive dados usados em estudos semânticos locais.

O usuário autorizou posteriormente a publicação desta entrega como 0.3.2, com versionCode 5, APK assinado e checksum, após testes e revisão de privacidade. Manter assinatura, app.keevo, schemas e exclusão de References.

## Refinamento pós-0.3.2 (sem nova release)

Estas decisões substituem a apresentação anterior de estabelecimentos, localização e formulários:

- Merchant.sectors associa um único cadastro aos setores EntryKind existentes. Consultas combinam classificação explícita, MerchantKind e evidência dos lançamentos; nunca inferir por nome. Ambíguos permanecem sem classificação. Postos só aparecem em outros setores quando houver associação/evidência legítima desse uso.
- Seletores recebem o setor do formulário e restringem pesquisa/recência a ele. Configurações → Postos usa classificação de combustível; Locais e estabelecimentos exclui esses postos e organiza demais cadastros por uso frequente, setores e Sem classificação, sem filtros adicionais. Referências em múltiplas seções mantêm o mesmo ID físico.
- Localização da despesa é independente do cadastro permanente. Captura explícita no ícone ao lado do local altera somente a posição do lançamento. Cadastro/edição do estabelecimento concentra endereço, coordenadas opcionais e captura própria. Sem geocodificação ou rastreamento; negar permissão não impede salvar.
- Outras tem descrição textual direta (Expense.description), valor/pagamento, estabelecimento/localização e observação, sem Mais opções. Descrição e observação são campos distintos; não inferir descrição de notas antigas.
- Motivo e acesso ao catálogo saem da UI; reasonId e reasons permanecem intactos no domínio/backup. Não confundir com categoria ou procedimentos.
- Fora do abastecimento, Valor/Total e Pagamento compartilham linha responsiva com fallback vertical. Abastecimento mantém sua linha de preço/volume/total e motorista/pagamento.
- Gráficos leves de meses e distribuição usam a mesma seleção financeira, memoizada; comparação automotiva por evento, sem contar procedimentos novamente. Valores ocultos não aparecem em rótulos ou descrições acessíveis.
- Backup lógico 4, leitura de 1–3 com defaults opcionais e IDs intactos; Room físico 1. Nenhuma migração destrutiva. Versão do app permanece 0.3.2/code 5; não publicar release ou incrementar sem pedido. Entregar APK assinado local e enviar commit/push somente após validação e privacidade.

## UX 0.3.3

- Ajustes ocupa uma rota própria sem a barra principal e retorna à aba anterior; um único Scaffold trata os insets da área. Preservar estado das abas.
- Cores de pagamento usam seletor visual HSV com sugestões, prévia, confirmação/cancelamento e hexadecimal avançado. ARGB anterior não muda sem escolha.
- Cadastro de estabelecimento usa endereço e GPS opcional; não apresentar latitude/longitude como campos comuns. Mapa adiado conforme docs/mapas.md; sem INTERNET.
- Relatórios têm contexto local Carro/Despesas/Juntos, Mês/Ano/Total, rosca por categorias reais e colunas anuais de 12 meses sem scroll horizontal. Total compara anos com paginação quando necessário. Detalhamento e presets não modificam filtros do histórico.
- Categorias de alimentação personalizadas mantêm sua classificação existente; não inferir supermercado/refeição pelo estabelecimento. Valores financeiros permanecem centavos inteiros; ponto flutuante apenas na geometria do gráfico. Ocultação também vale para acessibilidade.
