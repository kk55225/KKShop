# KKShop

[简体中文](README.md) · [API](docs/API.md) · [Engineering](docs/engineering.md) · [Security](SECURITY.md)

A Chinese-language storefront and seller console for studying transactional commerce. Explore the same order from both sides, from a coupon and a stock reservation through shipment, review and refund. The catalog includes 36 fictional products, 72 variants and 108 locally generated illustrations.

![Storefront](docs/shop.png)

## Run locally

Use JDK 21, Maven 3.9 and Node.js 22.12 or later. Run from the repository root.

```sh
npm ci --prefix web
npm run build --prefix web
mvn -B -ntp verify
java -jar target/kkshop.jar
```

Open the [store](http://127.0.0.1:4180/), choose 登录 and 体验买家. Open the [seller console](http://127.0.0.1:4180/seller) in a separate browser session and choose 体验卖家. The green headphones cost CNY 459. Claim and apply the starter voucher to pay CNY 439 with free shipping.

The default H2 database resets on exit. For local persistence use `docker compose up -d --build` with Docker Compose v2 and a free port 4180. The application uses Flyway and requires a fresh database. It does not import legacy data.

**Keep the demo on loopback.** Demo access includes an administrator session. All payments, tracking and refunds are simulated. Use fictional data only.

![Seller dashboard](docs/seller.png)

## Order reliability

RC2 adds server-side order filtering and cursor pagination. A regression creates 201 newer orders and verifies an older order can still be located and shipped, including a check of the tracking number from the buyer side. After the build, run `npm test --prefix web` to start a temporary H2 process for all browser and API checks. Use installed Edge on Windows. On Linux run `npx playwright install --with-deps chromium` from the web directory first.

[Design decisions](docs/architecture.md) · [Regression notes](docs/order-reliability.md) · [Seller order screen](docs/orders.png)

## Design

Vue 3, Pinia and TypeScript use a same-origin Spring Boot 4 API. The backend recalculates prices in integer cents, locks stock in SKU order and binds retries to the buyer and checkout payload. Each state transition records an event. Redis category caching and RabbitMQ publication are optional.

See [tests and configuration](docs/engineering.md), [asset provenance](THIRD_PARTY.md) and the [MIT license](LICENSE). Third-party dependencies retain their original terms.
