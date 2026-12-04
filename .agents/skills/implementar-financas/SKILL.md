---
name: implementar-financas
description: Implementa fluxos Android de despesas, pagamentos, histórico e relatórios do Keevo. Use ao construir funcionalidades deste projeto.
---

# Implementar funcionalidades financeiras

Ler AGENTS.md e os trechos pertinentes de docs/produto.md e docs/arquitetura.md. Localizar a etapa atual em docs/etapas.md; implementar uma fatia verificável, sem antecipar backend.

Separar regras monetárias da UI e usar persistência local como fonte de verdade. Despesas e Carro filtram por identidade de espaço. Reutilizar contrato de filtros entre lista, resumo e gráfico. UI em português, escura por padrão, baseada na paleta registrada no AGENTS.md.

No formulário, priorizar valor, categoria, data/hora e pagamento; detalhes opcionais não podem impedir registro offline. Solicitar GPS somente por ação explícita e aceitar recusa. Usar IDs de estabelecimento e pagamento; cor não substitui rótulo. Não guardar dados completos de cartão.

Para mudança de dados, cálculo ou migração, aplicar também a skill validar-dados-financeiros. Para dependências e APIs, consultar documentação oficial atual ao implementar.

Concluir com verificação proporcional: exercício da jornada alterada, testes das regras afetadas, build quando houver alteração executável e relato de limitações reais. Atualizar o estado da etapa, sem declarar funcionalidades planejadas como prontas.

Na 0.2.0, preservar o seletor Carro/Despesas no topo e o + central. Novos lançamentos usam tipos próprios; extras ficam recolhidos. Nenhuma marcação de pneus no formulário: só lembrete ocasional configurável.
