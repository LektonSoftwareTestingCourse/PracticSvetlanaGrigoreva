# А1 C4 Level 1 - Context

**Чего не хватало:** [architecture.md](../../../docs/architecture.md) содержит общую схему, но отдельная Context-диаграмма отсутствует
**Что сделано:** отделено ядро СМП от инициаторов транзакций, пользователя и внешнего BIN API

```mermaid
flowchart LR
    terminal["Внешний POS/ATM/ECOM терминал<br/>эмулятор Terminal Simulator"]
    merchant["Мерчант / эквайрер<br/>эмулятор Merchant Acquirer"]
    user["Пользователь дашборда"]
    subgraph boundary["Система микросервисного процессинга - СМП"]
        smp["Приём и маршрутизация транзакций<br/>авторизация, карты, журнал, уведомления<br/>Web Dashboard"]
    end
    bin["Внешний BIN Lookup API<br/>локальная тестовая реализация bin-lookup"]
    terminal -->|"sync HTTP/JSON: POST /api/transactions"| smp
    merchant -->|"sync HTTP/JSON: POST /api/transactions"| smp
    terminal -->|"sync HTTP: получение карт для сценария"| smp
    merchant -->|"sync HTTP: получение карт для сценария"| smp
    user -->|"HTTP: SPA и REST; WebSocket: обновления журнала"| smp
    smp -->|"sync HTTP GET /api/bin/{bin}"| bin
    smp -->|"sync HTTP POST /api/simulator/merchant/fee"| merchant
```

| Связь | Подтверждение реализацией |
|---|---|
| Терминал → СМП | [GatewayClient.java](../../../services/terminal-simulator/src/main/java/com/processing/terminalsimulator/client/GatewayClient.java): отправка операции и получение карт |
| Мерчант/эквайрер → СМП | [GatewayClient.java](../../../services/merchant-acquirer/src/main/java/com/processing/merchantacquirer/client/GatewayClient.java): `/api/transactions`, `/api/cards` |
| СМП → мерчант/эквайрер | [MerchantAcquirerClient.java](../../../services/switch/src/main/java/com/processing/service/MerchantAcquirerClient.java): получение комиссии; это обратная синхронная зависимость |
| Пользователь → Dashboard → Gateway / Logger | [nginx.conf](../../../services/dashboard/nginx.conf): `/api/` проксируется в Gateway, `/ws/` - в Logger |
| Authorization → BIN Lookup | [BinLookupClient.java](../../../services/authorization/src/main/java/com/processing/authorization/client/BinLookupClient.java); контракт локального стенда - [BinLookupController.java](../../../services/bin-lookup/src/main/java/com/processing/binlookup/controller/BinLookupController.java) |
| Входные API и физическое размещение | [application.yml](../../../services/gateway/src/main/resources/application.yml), [docker-compose.yaml](../../../docker-compose.yaml) |

Терминал и мерчант эмулируют внешних инициаторов; BIN Lookup эмулирует внешнего поставщика справочника. БД и брокер относятся к инфраструктуре СМП и не являются внешними акторами. При E2E платёжный путь поднимается целиком, внешний BIN API можно заменить управляемым HTTP-стабом. Обновления дашборда передаются по WebSocket
