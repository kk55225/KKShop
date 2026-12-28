# KKShop

[简体中文](README.md) · [API](docs/API.md) · [Engineering](docs/engineering.md) · [Security](SECURITY.md)

A Chinese-language storefront and seller console for studying transactional commerce. Explore the same order from both sides, from a coupon and a stock reservation through shipment, review and refund. The catalog includes 36 fictional products, 72 variants and 108 locally generated illustrations.

## v1.8.1 · Recovering a lost checkout response

When a connection drops, the buyer can check the outcome in the same tab after reconnecting. The server returns the original order or closes the unused key against late requests. The browser keeps only the pending request key for recovery. The [browser test](web/recovery-test.mjs) drops traffic before and after commit and checks the seller's response to concurrent updates. See the [design notes](docs/checkout-recovery.md) and [32 catalog regression cases](docs/guide-evaluation.json).

## Seller workspace and bundle planning

The [seller dashboard](http://127.0.0.1:4198/seller) links open shipments, refund requests and stock alerts to filtered views. Switch between 7 and 30 days or expand the daily table. Member pages and audit logs load only when opened. [Design review in Chinese](docs/review-1.7.md).

![Seller overview](docs/seller.png)

In the guide, expand 帮我配一套 to compare two or three products under a total budget including standard shipping. The cart fetches current prices on entry and leaves changed lines unchecked.

## Shopping assistant

Try the [shopping assistant](http://127.0.0.1:4198/?view=guide) in the Windows package or [use the default JAR port](http://127.0.0.1:4180/?view=guide). Pick the first example, compare up to three products and switch a variant to see how the price fits the original budget. Signing in from a product preserves the variant and quantity.

![Shopping by budget and use case](docs/guide.png)

The default local Chinese classifier uses character n-grams and TF-IDF. An optional Qwen or Ollama connection classifies a request only when a signed-in buyer opts in. The database supplies all prices and quantities. No model can place orders. See [setup and limitations](docs/shopping-guide.md), [regression cases](docs/guide-evaluation.json), [comparison](docs/compare.png) and the [seller restock planner](docs/restock.png).

## Transaction lab

**If a successful order loses its response, what happens when the buyer tries again?** Compare a conditional update, a pessimistic row lock and optimistic version checks in three separate H2 databases. Replay every sale, inspect stock changes and export CSV or JSON. The lab simulates response loss and redelivery while executing real SQL transactions. It never writes to the shop's inventory.

![Replaying sale 53 of 80](docs/lab.png)

Open [the lab](http://127.0.0.1:4198/lab) in the Windows demo or use [the JAR's default port](http://127.0.0.1:4180/lab). Choose 体验卖家 → 响应丢失 → 开始实验. The bundled [sample](docs/lab-sample.json) covers 240 buyers per strategy, 80 sales and 80 successful retries per group. Run `node scripts/check-lab.mjs docs/lab-sample.json` from the source root to verify the replay offline.

[Lab guide](docs/trade-lab.md) · [60-second API metrics](docs/runtime.png) · [Version history](docs/versions.md)

## Storefront

The seller console includes a [reconciliation dashboard](docs/operations.png), audited notification replay, bounded checkout concurrency, a local category cache and [offline Swagger UI](docs/api-docs.png). The [HTTP load test](docs/http-load.md) uses 24 buyer sessions and verifies that 72 logical submissions produce exactly 12 orders. After cancellation, all stock and offer slots are restored.

The shop supports [limited-time offers](docs/sales.png), [mobile checkout](docs/sale-phone.png) and [order notifications](docs/notices.png). One purchase per buyer and offer is enforced in the same transaction as the stock update. Cancellations, expiry and approved refunds release both resources.

![Storefront](docs/shop.png)

## Run locally

For the Windows demo, install Java 21, extract the release ZIP and double-click `KKShop-start.cmd`. Open [the storefront](http://127.0.0.1:4198/) or [Swagger UI](http://127.0.0.1:4198/api-docs.html). The launcher uses port 4198. Running the JAR directly uses port 4180.

To build from source, use JDK 21, Maven 3.9 and Node.js 22.12 or later. Run from the repository root.

```sh
npm ci --prefix web
npm run build --prefix web
mvn -B -ntp verify
java -jar target/kkshop.jar
```

Open the [store](http://127.0.0.1:4180/), choose 登录 and 体验买家. Open the [seller console](http://127.0.0.1:4180/seller) in a separate browser session and choose 体验卖家. The green headphones cost CNY 459. Claim and apply the starter voucher to pay CNY 439 with free shipping.

The default H2 database resets on exit. For local persistence use `docker compose up -d --build` with Docker Compose v2 and a free port 4180. Flyway supports fresh installations and upgrades from RC1, RC2, 1.0.0, 1.2.0, 1.5.0, 1.6.0, 1.6.1, 1.7.0 and 1.8.0. Back up existing data and rehearse upgrades on a copy. Unrelated legacy schemas are unsupported.

**Keep the demo on loopback.** Demo access includes an administrator session. All payments, tracking and refunds are simulated. Use fictional data only.

![Bundle estimate including delivery](docs/bundle.png)

## Order reliability

The order API supports server-side filtering and cursor pagination. A regression creates 201 newer orders and verifies an older order can still be located and shipped, including a check of the tracking number from the buyer side. After the build, run `npm test --prefix web` to start a temporary H2 process for all browser and API checks. Use installed Edge on Windows. On Linux run `npx playwright install --with-deps chromium` from the web directory first.

[Design decisions](docs/architecture.md) · [Regression notes](docs/order-reliability.md) · [Seller order screen](docs/orders.png)

## Design

Vue 3, Pinia and TypeScript use a same-origin Spring Boot 4 API. The backend recalculates prices in integer cents, locks stock in SKU order and binds retries to the buyer and checkout payload. Each state transition records an event. The local dispatcher delivers notifications without external services. An optional [Compose overlay](compose.events.yaml) enables Redis caching and RabbitMQ with publisher confirms, bounded consumer retries and a dead-letter queue. The [container workflow](https://github.com/kk55225/KKShop/actions/workflows/compose.yml) exercises a broker outage and a Redis IP change while the app stays online.

The [MySQL benchmark](docs/benchmark.md) measures a 20-ID page after 45,000 orders in a 50,000-row fixture. Median local time was 6.656 ms for OFFSET and 1.054 ms for keyset pagination including anchor lookup. This measures ID selection only. See [deployment and recovery](docs/operations.md) for details.

See [release steps](docs/release.md), [tests and configuration](docs/engineering.md), [asset provenance](THIRD_PARTY.md) and the [MIT license](LICENSE). Third-party dependencies retain their original terms.
