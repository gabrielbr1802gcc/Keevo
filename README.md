# Keevo

Meu app de gastos da casa e do carro, offline e sem complicação.

Android 8 ou superior. Tema escuro, histórico configurável, categorias da casa e alimentação, veículos, abastecimentos, pagamentos com cores e final de cartão, localização opcional e relatórios filtráveis por período, categoria, estabelecimento e pagamento.

[Baixar o APK](https://github.com/gabrielbr1802gcc/Keevo/releases/latest) · [Licença GPL-3.0](LICENSE)

## Instalar e guardar seus dados

Baixe `Keevo-0.1.0.apk` na seção Releases, abra no Android e autorize a instalação pelo aplicativo usado para baixar. Nas próximas versões, instale por cima, sem desinstalar.

Em **Ajustes → Exportar backup JSON**, salve uma cópia antes de trocar de aparelho ou desinstalar. Para recuperar, escolha **Restaurar backup JSON** e confira a prévia: a restauração substitui os dados atuais. A versão anterior à última restauração pode ser recuperada nos ajustes.

O app não pede internet nem tem anúncios ou conta. Localização só é solicitada ao tocar em “Usar minha localização”. Banco e JSON não têm criptografia adicional; guarde seus backups em local privado. O backup automático do Android está desativado.

## Compilar

Requer JDK 17 e Android SDK 35. Abra `android/` no Android Studio ou configure o SDK em `android/local.properties`:

```properties
sdk.dir=/caminho/do/android-sdk
```

```sh
cd android
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

O APK de desenvolvimento fica em `android/app/build/outputs/apk/debug/`. Os testes usam dados fictícios e Robolectric, sem aparelho conectado. Para distribuição, configure sua própria assinatura conforme [distribuição](docs/distribuicao.md). APKs assinados com outra chave não atualizam a distribuição original.

## Próximas versões

CSV, sincronização opcional, parcelas e contas recorrentes. Estes recursos ainda não estão implementados. A primeira versão tem relatórios por valor/frequência e preço por litro; não calcula consumo médio do veículo.

[Arquitetura](docs/arquitetura.md) · [Plano](docs/etapas.md) · [Verificações e limitações](docs/estado.md)
