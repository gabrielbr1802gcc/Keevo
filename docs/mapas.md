# Localização e avaliação de mapas — 0.3.3

Esta versão mantém endereço manual opcional e captura pontual da posição, iniciada
pelo usuário. O cadastro não apresenta latitude/longitude editáveis; coordenadas
anteriores permanecem preservadas e podem ser atualizadas/removidas pela ação de
localização. Não exige permissão para salvar. A posição do lançamento continua
independente do endereço permanente do estabelecimento.

Não foi implementado seletor por mapa. Abrir um aplicativo de mapas externo não
resolveria, por si só, a seleção que retorna coordenadas ao Keevo.

## Alternativas consideradas

| Alternativa | Condições e consequência |
| --- | --- |
| Google Maps SDK | Exige projeto, chave e faturamento habilitado; termos proprietários e serviço online. A chave embarcada é inspecionável e requer restrições, não pode ser tratada como segredo. Não adotado nesta versão. |
| Renderizador aberto com dados OpenStreetMap | Requer avaliar licença do renderizador e dados, atribuição, origem dos tiles, privacidade e armazenamento. O serviço padrão de tiles da OSMF não permite download para uso offline. Não basta adicionar uma biblioteca. |
| Mapa inteiramente offline | Viável com motor e pacotes de dados licenciados para redistribuição/uso offline, mas implica tamanho, atualização e gerenciamento desses pacotes. Precisa de escopo próprio e testes. |

Nenhuma nova dependência, chave, permissão INTERNET, requisição de mapa ou
geocodificação foi adicionada. A decisão favorece um cadastro simples e funcional
sem conectar o aparelho a provedores de mapas.

Fontes oficiais consultadas:

- [Google Maps SDK: uso e faturamento](https://developers.google.com/maps/documentation/android-sdk/usage-and-billing).
- [Google Maps: configuração e restrição de chave](https://developers.google.com/maps/documentation/android-sdk/get-api-key).
- [OSMF: política do serviço de tiles](https://operations.osmfoundation.org/policies/tiles/).
- [OSMF: licença dos dados](https://osmfoundation.org/wiki/FAQ).
