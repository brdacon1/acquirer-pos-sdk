# ingenico

Implementação do terminal Ingenico. Aqui entra o que fala direto com o SDK do fabricante:

- `data/datasource/`: implementação do datasource do `device` (leitor e kernel) e do `system` (relógio), chamando o SDK Ingenico (leitor, kernel EMV, integridade). Implementa os contratos de `sdk-terminal/shared`.
- `data/repository/`: se o fabricante exigir tradução, implementação dos repositórios (mesmo padrão do `UserRepositoryImpl` do Flutter).
- `domain/usecase/`: regras específicas do Ingenico, quando houver.
- `IngenicoBinds.kt`: monta os datasources do Ingenico para o `pos-sdk`.
