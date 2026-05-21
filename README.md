# Zemen EShare - SMPP Client Hub 📡

A production-grade, highly reactive **SMPP Client Gateway and Control Center** built with **Spring Boot 3.3.0**, **Java 21 (LTS)**, and standard Netty asynchronous SMPP connections. 

Rather than a simple console runner, this application serves as a complete integration center, packaging a persistent SQL transaction ledger, robust self-healing auto-reconnection monitors, and a visually stunning glassmorphic single-page dashboard loaded with real-time analytics and live streaming debug consoles.

---

## 🚀 Key Visual & Functional Features

* **Glassmorphic Control Center UI**: A modern, dark-themed dashboard displaying real-time connection badges (with pulsing glow indicators), metrics trackers, manual bind toggles, and formatted logs.
* **Server-Sent Events (SSE) Stream**: Low-latency, reactive stream pushing SMS status updates, rolling operational traces, and KPI metrics directly from the Netty gateway to the browser interface.
* **Outbound SMS Dispatcher (MT)**: Support for custom source shortcodes, TON (Type of Number), NPI (Numbering Plan Indicator) overrides, character-count safeguards, and validation.
* **Self-Healing Connection Engine**: Background polling schedule that detects lost SMSC bounds and automatically manages exponential-backoff reconnection loops.
* **Robust Delivery Receipt (DLR) parsing**: Intercepts delivery reports, decodes them via regex, and matches them to outbound database records. Features automatic **Decimal-to-Hex and Hex-to-Decimal matching fallbacks** to maintain consistency across different SMSC naming structures.
* **Mobile Originated (MO) Receiver**: Directs inbound SMS messages sent to your shortcode directly into the persistent ledger and updates the dashboard instantaneously.
* **Persistent SQL Transaction Ledger**: Database ledger with built-in search filters for reviewing all transactions, outbound/inbound routes, or transmission failures.

---

## 📂 Project Directory Structure

```text
java-sms/
├── pom.xml                                      # Maven dependency manager (Java 21, Spring Boot 3.3.0, SMPP Client 1.0.8)
├── .env                                         # Local configuration file (ignored in production repository)
├── README.md                                    # Project developer manual
├── docs/
│   └── prd.md                                   # Original SMPP client specifications
├── src/
│   └── main/
│       ├── java/
│       │   └── com/zemen/eshare/smpp/
│       │       ├── SmppClientApplication.java    # Spring Boot bootstrapper & .env loader
│       │       ├── config/
│       │       │   └── SmppProperties.java       # Configuration binding class
│       │       ├── entity/
│       │       │   └── SmsMessage.java           # JPA Entity for local ledger (MT/MO messages)
│       │       ├── repository/
│       │       │   └── SmsMessageRepository.java # JPA Repository interfaces
│       │       ├── service/
│       │       │   ├── SmppGatewayService.java   # Session boundary and submitSm engine
│       │       │   ├── SmppClientHandlerImpl.java# DeliverSm PDU (MO & DLR) processing listener
│       │       │   └── SseService.java           # Real-time Server-Sent Events broadcaster
│       │       └── controller/
│       │           ├── SmsController.java        # REST controllers (SMS submissions, metrics, unbinds)
│       │           └── SseController.java        # Emitter exposing SSE streams
│       └── resources/
│           ├── application.yml                  # Global application profiles and log parameters
│           └── static/                          # Web Control Center Dashboard
│               ├── index.html                   # HTML 5 interface
│               ├── css/
│               │   └── style.css                # Premium vanilla glassmorphism styles
│               └── js/
│                   └── app.js                   # Interactive API client and EventSource listener
```

---

## 🛠️ Requirements & Setup

Before building, ensure you have:
* **Java SDK 21** or later.
* **Apache Maven 3.9+** installed in your system path.

### 1. Local Configuration (`.env`)
Create a `.env` file in the root directory of your project (a template is provided in the repository). This file contains all sensitive SMSC credentials. The application reads this on startup:

```ini
# SMSC Gateway Connection
SMPP_HOST=localhost
SMPP_PORT=2775

# SMSC Credentials
SMPP_SYSTEM_ID=YOUR_SYSTEM_ID
SMPP_PASSWORD=YOUR_PASSWORD
SMPP_BIND_TYPE=TRANSCEIVER

# Shortcode Source Settings
# TON=3 and NPI=0 represent Shortcode values
SMPP_SOURCE_ADDRESS=12345
SMPP_SOURCE_TON=3
SMPP_SOURCE_NPI=0
```

---

## 📦 Building, Running, and Packaging

### Compile the Source Code
Verify all files syntactically compile cleanly:
```bash
mvn clean compile
```

### Run Locally (Development)
Boot the Spring Boot microservice directly from Maven:
```bash
mvn spring-boot:run
```
Once booted, access the web control panel by navigating your browser to:
**`http://localhost:8081`**

### Package as an Executable Fat JAR
Compile and bundle all classes and nested dependencies into a single deployable artifact:
```bash
mvn package -DskipTests
```
This produces an optimized execution artifact:
`target/smpp-client-app-1.0.0.jar`

### Running the Packaged Artifact (Production Deployment)
To start the packaged gateway in staging or production environments, execute the fat JAR:
```bash
java -jar target/smpp-client-app-1.0.0.jar
```

---

## 🔌 API Documentation (Developer Endpoints)

The microservice exposes standard, clean REST APIs that other services in the Zemen EShare ecosystem can invoke:

### 1. Send Outbound SMS (MT)
Submits a message to the SMSC queue.
* **Endpoint**: `POST /api/sms/send`
* **Request Body (`application/json`)**:
```json
{
  "destination": "+251911000000",
  "text": "Hello from Zemen EShare SMPP Client!",
  "source": "12345"
}
```
* **Success Response (`200 OK`)**:
```json
{
  "id": 1,
  "messageId": "smsc_returned_id_57832",
  "source": "12345",
  "destination": "+251911000000",
  "text": "Hello from Zemen EShare SMPP Client!",
  "status": "SENT",
  "direction": "OUTBOUND",
  "createdAt": "2026-05-18T11:45:00",
  "updatedAt": "2026-05-18T11:45:01",
  "errorMessage": null
}
```

### 2. Retrieve Transaction Ledger Logs
Returns the 100 most recent sent/received messages.
* **Endpoint**: `GET /api/sms/logs`

### 3. Get Gateway Bind Status & Properties
Returns the current SMSC connection status and structural attributes.
* **Endpoint**: `GET /api/smpp/status`

### 4. Toggle SMPP Connections Manually
* **Bind Session**: `POST /api/smpp/connect` (dispatches asynchronous bind worker)
* **Unbind Session**: `POST /api/smpp/disconnect` (cleanly tears down transceiver socket)

---

## 📊 Database Console Access

For quick debugging and data structure audits, you can access the SQL database console directly in your browser:
* **URL**: `http://localhost:8081/h2-console`
* **JDBC URL**: `jdbc:h2:mem:smppdb`
* **Username**: `sa`
* **Password**: `password`
