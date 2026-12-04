# Produto e experiência

## Objetivo

Registrar e entender gastos cotidianos com poucos passos e detalhes suficientes para descobrir onde, quando, como e com o que se gasta. A inspiração no Drivvo é funcional: histórico, registros descritivos e relatórios; não copiar telas, marca ou ativos.

## Organização

Casa contém grupos Contas da casa (energia, água, aluguel, internet, gás e manutenção) e Alimentação (mercado, feira, delivery e refeições). Categorias são editáveis e podem ser arquivadas sem perder o histórico. Compras podem ter estabelecimento e observação.

Carro possui veículos separados e categorias como combustível, manutenção, seguro, impostos e estacionamento. Abastecimento pode registrar litros, combustível, hodômetro e tanque completo. Consumo só será calculado quando a sequência e os dados sustentarem a conta; ausência de informação não equivale a zero. Identificação por apelido, sem exigir placa.

## Navegação e histórico

Entrada padrão: histórico em ordem de ocorrência, mais recente primeiro, agrupado por dia. Exibir valor, categoria, espaço, estabelecimento, data/hora e indicador de pagamento. Acesso rápido para adicionar, editar, consultar e excluir com confirmação ou possibilidade de desfazer.

Configurações permitem escolher tela inicial, espaço padrão, campos visíveis e ordenação do histórico. Filtros por período, espaço, categoria, estabelecimento, veículo e pagamento devem persistir de forma previsível e oferecer limpar filtros. Estado vazio explica como começar. Oferecer opção para ocultar valores na tela.

## Adicionar lançamento

Escolher Casa ou Carro. Em Casa, escolher Contas da casa ou Alimentação e depois a categoria. Pedir valor, data/hora preenchida com o instante atual e forma de pagamento. Permitir editar data, escolher estabelecimento, descrição e local manual. Carro pede veículo e apresenta apenas campos pertinentes à categoria.

Cadastro rápido não deve exigir descrição, coordenadas ou cadastro prévio de estabelecimento. Permitir salvar offline. Valor zero ou negativo não representa despesa comum: correção, reembolso e estorno devem ter semântica própria quando implementados.

Pagamento: dinheiro, Pix e cartão; apelido e cor configurável para cada opção. Cartão exibe apenas final de quatro dígitos. Cor é detalhe visual, nunca o único identificador. Não pedir CPF, chave Pix ou dados de autenticação.

Localização: ação explícita “Usar minha localização”, com explicação curta. Guardar horário e coordenadas somente se autorizado. Sem rastreamento em segundo plano. Nome do estabelecimento é informado/escolhido pelo usuário; GPS não identifica uma loja sozinho. Geocodificação futura exige avaliar envio de coordenadas e disponibilidade offline.

## Relatórios

Primeira versão: total no período, evolução temporal e distribuição por categoria e estabelecimento. Permitir escolher Casa, Carro ou ambos, categorias, pagamentos, locais e veículos incluídos. Mostrar filtros ativos, unidade, período e tratamento dos reembolsos. Mesma seleção gera o mesmo total no resumo, gráfico e lista detalhada.

Perguntas suportadas: onde compro mais vezes? Onde gasto mais? Qual posto recebeu mais dinheiro no mês? Frequência conta compras distintas; gasto soma valores elegíveis. Abastecimento também pode comparar preço por litro e volume; não confundir posto mais frequentado, maior gasto e maior preço unitário.

Períodos com início inclusivo e fim exclusivo, interpretados no fuso escolhido. Incluir grupo “Sem estabelecimento” para não ocultar gastos sem local. Permitir salvar configurações de relatórios; escolher séries e métricas mais avançadas pode vir depois.

## Portabilidade e privacidade

Exportar e importar JSON já na primeira versão utilizável, incluindo cadastros, lançamentos e preferências portáveis. Exibir que backup contém dados sensíveis e pode conter localização. Não chamar JSON de backup criptografado. Compartilhamento e armazenamento são escolhidos pelo usuário.

CSV fica para etapa posterior e deve respeitar os filtros do relatório, formato documentado e proteção contra fórmulas de planilha. CSV é análise tabular, não substituto do backup completo.

Sem analytics, publicidade, conta obrigatória ou transmissão silenciosa. Não prometer sigilo absoluto: dispositivos, backups e permissões têm limites. Definir política explícita para backup do sistema Android antes da distribuição. Sincronização futura é opt-in, com desenho de segurança próprio e exclusão/exportação de dados.

## Decisões abertas

Nome definido: Keevo. Licença escolhida: GPL-3.0-only. Permanecem abertas: distribuição em lojas; preferência por eventual iOS/web; provedor e modelo de confiança da sincronização; necessidade de parcelas, vencimentos, recorrências, receitas e anexos. Estes últimos não bloqueiam o registro inicial e não são recursos prometidos do MVP.

## Revisão aprovada para 0.2.0

A navegação principal passa a Carro e Despesas, com seletor central no topo. Casa passa a ser um tipo de Despesas, ao lado de Alimentação e Outras. O + central da barra inferior abre os tipos de lançamento e Lembrete. As abas de edição permitem alternar tipos sem uma lista longa de todos os campos.

Abastecimento concentra veículo e data/hora em controles discretos editáveis, combustível em seleção, hodômetro e uma linha de preço/L, litros e total com cálculo de qualquer terceiro valor. A confirmação de tanque cheio/parcial alimenta médias por intervalos completos. Serviços reúne manutenção, impostos, estacionamento e outros no seletor de categoria. Local, observações, GPS e cadastros extras ficam recolhidos.

O feedback sobre pneus foi esclarecido: não incluir marcação de pneus no abastecimento. Criar apenas lembrete ocasional de calibragem, padrão de 30 dias, com edição, adiamento e desativação. Lembretes manuais aceitam data ou hodômetro, e avisos locais opcionais.

Importar CSV do Drivvo em Ajustes com prévia, destino, formato numérico/data, associação de colunas, erros por linha e opção explícita de importar apenas válidas. Despesas, serviços e abastecimentos suportados em km/L/BRL; não substituir registros existentes. Exportação CSV segue futura. README em inglês; interface permanece em português.
