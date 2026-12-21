# Produto e experiência — evolução automotiva local

Keevo mantém sua arquitetura e identidade: app pessoal GPL-3.0-only, offline, interface pt-BR, README em inglês, paleta escura/clara existente, cartões arredondados, navegação flutuante e + com hub por contexto. Base distribuída: 0.3.2. Os refinamentos pós-0.3.2 abaixo seguem em desenvolvimento, sem alteração da versão ou nova release.

## Contexto e gestão

Carro tem veículo ativo persistente, identificado no cabeçalho por símbolo local, fabricante informada (ou nome existente), tipo/ano e leitura conhecida. Tocar no card abre diretamente a página Veículos; selecionar outro veículo ali troca o contexto automotivo inteiro. Histórico, indicadores, relatórios, lembretes e formulários usam esse veículo por padrão. Outros veículos entram apenas por filtro explícito. Despesas continua independente, incluindo Casa, Alimentação e Outras.

Veículos e motoristas só são criados, editados e arquivados em Configurações. Seletores e importadores apenas escolhem existentes ou encaminham à gestão. A gestão abre por cima do lançamento/importação, preservando o rascunho montado. Sem veículos, há atalho para Configurações → Veículos.

Cadastro mínimo de veículo: nome/apelido e tipo. Seções opcionais: marca/modelo/anos, propulsão/flex e combustíveis compatíveis, tanques, distância e leitura inicial, documentação opcional, aquisição/venda e observações. Não inferir atributos de apelidos nem exigir placa/VIN/Renavam. Motorista: apelido, observação e arquivamento; sem CPF/CNH. Padrão é opcional.

Configurações tem grupos e subpáginas de preferências, veículos, motoristas, combustíveis, postos/locais, tipos de serviço, categorias/despesas, pagamentos, dados/privacidade, lembretes e sobre. Catálogos arquivados mantêm vínculos históricos. Filiais não são fundidas apenas pelo nome.

## Uso automotivo

Timeline compacta por mês/ano, com ligação vertical, ícones funcionais, total mensal e somente indicadores válidos. Abastecimento prioriza combustível, valor, leitura, quantidade, preço e data. Serviço mostra primeiro procedimento + quantidade dos demais e valor único. Abrir permite editar/consultar todos os procedimentos. Lembretes aparecem em lista curta no topo.

Abastecimento: veículo, data/hora, hodômetro com leitura anterior pertinente à data do lançamento, combustível restrito à lista configurada do veículo, preço/L + litros + total, tanque completo/parcial, posto e motorista opcional. Motorista e pagamento ficam lado a lado no fluxo principal. Observações e abastecimento omitido ficam na única seção Mais opções. Descontos históricos são preservados, mas não têm campo no abastecimento. O Switch de tanque cheio inicia desligado e restaura o estado na edição. Os dois últimos campos válidos editados calculam o terceiro com BigDecimal; entrada inválida não apaga valores manuais. Layout alternativo para fonte ampliada/tela estreita. GPS é opcional, pontual e solicitado pelo usuário.

Serviços mantêm um evento financeiro único com procedimentos e valores individuais. A soma dos procedimentos é o total; não somar o evento novamente na distribuição por procedimento. Serviços simples antigos continuam válidos. Desconto é informação já incorporada no total/valores informados, sem subtração automática adicional.

O hub preserva os seis tipos e o grid por contexto, com fade, scale discreto e pequeno deslocamento em cerca de 190 ms. Escala de animação desativada no sistema remove a duração. Voltar e restauração do hub aberto continuam disponíveis.

## Indicadores

Médias são distância total elegível / volume total elegível de intervalos fechados entre tanques completos. Parciais intermediários entram, o tanque inicial não. Leitura ausente, regressiva/igual, abastecimento omitido e mudança incompatível de combustível/unidade quebram a janela. Não misturar veículos, combustíveis e unidades, nem tirar média aritmética de km/L.

Indicadores mensais usam apenas dados selecionados. Um intervalo só entra no resumo se todos seus eventos forem elegíveis dentro do mês/período. A média individual fica no evento que fecha o intervalo. Distância observada exige pelo menos duas leituras crescentes; custo por distância exige que todos os eventos selecionados tenham leitura na mesma janela. É gasto selecionado / distância observada, não custo de combustível efetivamente consumido. Comparação anterior só aparece com base existente e cobertura de ambos os meses pelos limites do filtro. Informações desconhecidas ficam ausentes; nunca preencher com zero, prever autonomia ou projetar hodômetro.

## Dados e importação

Backup Keevo e JSON externo Drivvo são fluxos distintos. CSV existente permanece. JSON aceita arquivos de abastecimentos/serviços juntos ou separados e detecta conteúdo pelos identificadores. Cada veículo de origem deve ser associado a um veículo já cadastrado; compartilhar um destino exige confirmação. Origem de motorista/pagamento é preservada; motorista só é associado a cadastro existente por escolha do usuário.

Prévia informa encontrados, válidos, duplicados, conflitos, candidatos CSV/JSON, problemas, estabelecimentos, procedimentos, volumes derivados e total. Identidade externa usa provedor, escopo, tipo, veículo externo e id_unico ou ID de registro. Mesmo arquivo é idempotente; alterações de origem viram conflitos, sem substituir edições locais. Candidatos CSV/JSON são conservadores e exigem decisão explícita. Importação parcial requer escolha. Confirmação acrescenta dados em transação, nunca substitui Ledger nem cria veículos/motoristas.

Volume ausente só pode ser derivado, com consentimento, para registro simples líquido com preço positivo e sem desconto: total / preço, HALF_UP em 3 casas. Proveniência preserva fornecido/derivado. Múltiplos combustíveis, recargas, gratuidade, parcelamento não trivial e regras insuficientes são relatados, não inventados. data é o evento; data_acao é metadado de origem. Datas sem offset usam o fuso explicitado na prévia; sem hora, a informação é marcada desconhecida.

## Privacidade e limites

References/refs contém referências privadas e não entra no Git ou APK. Nenhum material real vira fixture, screenshot pública ou log de registros. Sem API/login/scraping Drivvo, rede, analytics, backend ou geocodificação externa. Importar/exportar próprios dados permanece gratuito.

Imagens de veículos/anexos, recarga elétrica/quantidades não líquidas e horímetro ficam preparados no cadastro quando pertinente, mas sem fluxo incompleto. Lembrete mensal de pneus permanece editável/desativável, sem perguntas de calibragem nos abastecimentos. Avisos opcionais e antecedência por data/distância usam somente leituras registradas.

## Refinamento 0.3.1

Tipo fixo após o hub; retorno com confirmação quando há alterações relevantes. Check Salvar no header dos lançamentos e lembretes, sem botão inferior redundante. Erros preservam campos; envio repetido é bloqueado enquanto a gravação está pendente.

Configurações possui header contextual independente, incluindo títulos e retorno nas subpáginas. Ocultar valores fica nas preferências. Pesquisa temporária pela lupa do histórico procura tipo, combustível, categoria, estabelecimento, procedimentos, observações, motorista, pagamento e identificação de veículo; comparação ignora acentos e caixa e mantém filtros/contexto/veículo. Limpar restaura a timeline normal.

## Refinamento contextual 0.3.2

Novos abastecimentos começam com combustível compatível, motorista e posto do último abastecimento do mesmo veículo. Escolhas manuais válidas não são sobrescritas ao trocar veículo. Veículos antigos sem combustíveis definidos continuam preservados; novos abastecimentos pedem configuração explícita, sem inferência automática.

Postos e estabelecimentos abrem uma tela compartilhada de seleção com pesquisa e ordenação pelo uso mais recente. Criar e selecionar um local retorna ao rascunho. Identidade considera endereço/coordenadas e origem; nome igual não basta para fundir filiais.

Pagamento pode ficar Não informado, inclusive ao editar registros importados. Essa ausência não aparece como opção do menu: limpar a seleção restaura o estado. Métodos conhecidos continuam disponíveis, inclusive importados cujo tipo seja UNKNOWN.

Relatórios usam Mês/Ano/Total com navegação pelo período e um único acesso a filtros de itens. Totais, gráficos e métricas consomem a mesma seleção. Configurações analíticas e presets existentes continuam disponíveis; períodos personalizados ficam recolhidos nos filtros e presets existentes são preservados.

## Pós-0.3.2: setores, localização e leitura visual

Estabelecimentos têm associações múltiplas aos setores já usados no hub. O seletor recebe o contexto, pesquisa apenas locais pertinentes e ordena por uso recente nesse setor. Tipo cadastrado e lançamentos históricos são evidência de classificação; nomes não são usados para adivinhá-la. Ambíguos ficam preservados em Sem classificação. O mesmo ID pode aparecer em várias seções, sem duplicação física. Postos ficam na gestão própria; demais locais aparecem por frequência e setor, sem filtros na página.

A linha do estabelecimento inclui captura de localização opcional. Com posição existente, o mesmo ícone permite atualizar ou remover. Essa posição pertence à despesa e não reescreve o endereço/posição permanente do local. Nome, endereço, coordenadas e captura do cadastro ficam no editor do estabelecimento. Falha ou recusa de permissão não bloqueia a despesa; não há mapas online ou geocodificação.

Outras oferece Qual despesa? antes do valor, com descrição preservada no histórico, edição, pesquisa e backup, separada da observação. Não há Mais opções nesse formulário. Motivo deixa de ser controle em todas as categorias; dados históricos permanecem. Valor ou total calculado e pagamento compartilham linha fora do abastecimento, empilhando em telas/fontes que precisem.

Relatórios mantêm Mês/Ano/Total e filtros/presets. Meses com registros são comparados em barras leves quando há mais de um mês. Distribuição mostra valores e proporções; Carro oferece agrupamento de abastecimento e serviços/manutenção. Métricas de consumo/custo usam a lógica anterior. Valores ocultos são suprimidos também dos rótulos acessíveis; nenhuma dependência gráfica foi adicionada.

## Refinamento 0.3.3

Ajustes passa a ocupar uma área independente, sem a barra principal, com títulos,
retorno e estado anterior preservado. Pagamentos oferecem seletor visual de cor,
confirmação/cancelamento e hexadecimal apenas em opção avançada. Endereço e captura
pontual substituem coordenadas editáveis; mapas permanecem futuros, conforme mapas.md.

Relatórios oferecem contexto próprio Carro/Despesas/Juntos, sem alterar filtros do
histórico. Mês/Ano/Total permanecem. Rosca detalha grupos financeiros reais; colunas
empilhadas mostram janeiro a dezembro, sem scroll horizontal. Total compara anos,
com até seis por página. Alimentação usa categorias existentes, inclusive as
personalizadas, sem inferência por nome de estabelecimento. A análise detalhada
mantém métricas, filtros avançados e presets. Ocultação cobre valores e acessibilidade.
