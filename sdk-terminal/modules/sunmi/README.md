# sunmi

Implementação do terminal Sunmi, com a mesma estrutura do `ingenico`:

- `data/datasource/`: implementação do datasource do `device` (leitor e kernel) e do `system` (relógio), chamando o SDK Sunmi (leitor, kernel EMV, integridade). Implementa os contratos de `sdk-terminal/shared`.
- `data/repository/`: tradução, quando necessária.
- `domain/usecase/`: regras específicas do Sunmi, quando houver.
- `SunmiBinds.kt`: monta os datasources do Sunmi para o `pos-sdk`.
