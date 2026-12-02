rootProject.name = "acquirer-pos-sdk"

// sdk-terminal: o que fala com a máquina. Contratos (shared) e implementações por fabricante (modules).
// pos-sdk: o SDK de pagamento que consome os módulos do sdk-terminal, com a regra de negócio (modules).
include(
    ":sdk-terminal:terminal-contract",
    ":sdk-terminal:modules:device",
    ":sdk-terminal:modules:hardware-simulator",
    ":pos-sdk:contract",
    ":pos-sdk:modules:acquirer",
    ":pos-sdk:modules:payment",
    ":pos-sdk:implementation",
    ":pos-sdk:mock-data",
    ":pos-sdk:simulation",
    ":pos-sdk:simulator-cli",
    ":pos-sdk:tests",
)
