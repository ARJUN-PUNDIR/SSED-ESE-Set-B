# SSED End-Semester Examination — Set B: Online Food Ordering System (`AI316B`)

## Student & Submission Details

| Field | Details |
| :--- | :--- |
| **Student Name** | ARJUN SINGH PUNDIR |
| **University Roll No.** | `202401100400047` |
| **Branch / Section** | `CSE(AIML)-A` |
| **GitHub Profile** | https://github.com/ARJUN-PUNDIR |
| **Forked Repository** | https://github.com/ARJUN-PUNDIR/SSED-ESE-Set-B |
| **Upstream Repository** | https://github.com/atindeRR/SSED-ESE-Set-B |
| **Pull Request URL** | https://github.com/atindeRR/SSED-ESE-Set-B/pull/8 |
| **Original Question Paper** | [docs/QUESTION_PAPER.md](docs/QUESTION_PAPER.md) |

---

## Architecture & Live Endpoints

The **Online Food Ordering System (Campus Eats)** consists of an Angular 18 frontend served by Nginx, a Java 17 Spring Boot 3.3 REST API with Actuator/Micrometer Prometheus instrumentation, and a persistent MySQL 8.0 database deployed on Kubernetes in the `food-ordering` namespace, monitored by Prometheus, `kube-state-metrics`, and Grafana in the `monitoring` namespace.

| Component | Access / Registry URL | Kubernetes Resource |
| :--- | :--- | :--- |
| **Frontend (Angular + Nginx)** | `http://127.0.0.1:8081` (`kubectl port-forward -n food-ordering svc/frontend 8081:80`) / NodePort `30080` | `svc/frontend` (`food-ordering`) |
| **Ingress (`ingress-nginx`)** | `http://127.0.0.1:8082` (`kubectl port-forward -n ingress-nginx svc/ingress-nginx-controller 8082:80`) | `ingress/food-ordering-ingress` (`food-ordering`) |
| **Backend API & Metrics** | Internal `http://backend.food-ordering.svc.cluster.local:8080` (`/api/menu`, `/api/orders`, `/health`, `/actuator/prometheus`) | `svc/backend` (`ClusterIP: 8080`) |
| **MySQL Database** | Internal `mysql.food-ordering.svc.cluster.local:3306` | `svc/mysql` (`ClusterIP: 3306`) + `pvc/mysql-pvc` |
| **Prometheus UI & API** | `http://127.0.0.1:9090` (`kubectl port-forward -n monitoring svc/prometheus 9090:9090`) / NodePort `30090` | `svc/prometheus` (`monitoring`) |
| **Grafana Dashboard** | `http://127.0.0.1:3000` (`admin` / `admin`) (`kubectl port-forward -n monitoring svc/grafana 3000:3000`) / NodePort `30300` | `svc/grafana` (`monitoring`) |
| **Frontend Docker Hub Image** | https://hub.docker.com/r/arjunpundir/food-ordering-frontend (`arjunpundir/food-ordering-frontend:1.0.0`) | `sha256:da08fbcf094172d706bada4b046dd0bd85ef610a48455648775751abbac5f32c` |
| **Backend Docker Hub Image** | https://hub.docker.com/r/arjunpundir/food-ordering-backend (`arjunpundir/food-ordering-backend:1.0.0`) | `sha256:a9c544bfbfb4aeebf633a8e54f1a0d0f905c2a649dcac55ea086590497b41bf7` |

---

## Q1. Containerization & Kubernetes Deployment (50 Marks)

### Part A — Multi-Stage Dockerfiles & Registry Push

1. **Backend ([backend/Dockerfile](backend/Dockerfile)):**
   * Stage 1 (`maven:3.9.9-eclipse-temurin-17`): downloads Maven dependencies (`mvn -B dependency:go-offline`) and builds the Spring Boot JAR (`mvn -B -DskipTests clean package`).
   * Stage 2 (`eclipse-temurin:17-jre-jammy`): runs as a non-root `app` user, copies only the compiled `app.jar`, and exposes port `8080`.
   * Database connection is injected via environment variables (`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`).
   * [MenuController.java](backend/src/main/java/edu/lab/food/MenuController.java) initializes `menu_items` and `orders` tables in MySQL on startup (with retry backoff), persists submitted demo orders in MySQL, exposes `/health` (verifying `SELECT 1` DB connectivity), and supports optional `?delayMs=` on `/api/menu` plus `/api/simulate-error` for controlled monitoring tests.
   * [application.properties](backend/src/main/resources/application.properties) enables Prometheus histogram buckets (`management.metrics.distribution.percentiles-histogram.http.server.requests=true`) and explicit SLO buckets (`50ms,100ms,250ms,500ms,1s,2s,5s`).

2. **Frontend ([frontend/Dockerfile](frontend/Dockerfile) & [frontend/nginx.conf](frontend/nginx.conf)):**
   * Stage 1 (`node:20-alpine`): installs packages (`npm install`) and builds the Angular 18 production bundle (`npm run build` -> `dist/food-ui/browser`).
   * Stage 2 (`nginx:1.27-alpine`): serves the static bundle on port `80` and reverse-proxies `/api/`, `/actuator/`, and `/health` to `http://backend:8080` with standard forwarding headers (`Host`, `X-Real-IP`, `X-Forwarded-For`, `X-Forwarded-Proto`).

3. **Build & Docker Hub Push Commands:**
   ```bash
   docker build -t arjunpundir/food-ordering-backend:1.0.0 ./backend
   docker build -t arjunpundir/food-ordering-frontend:1.0.0 ./frontend
   docker push arjunpundir/food-ordering-backend:1.0.0
   docker push arjunpundir/food-ordering-frontend:1.0.0
   ```
   *(A local [docker-compose.yml](docker-compose.yml) is also provided for single-host testing.)*

**Docker Hub Registry Evidence (`arjunpundir/food-ordering-backend:1.0.0` & `arjunpundir/food-ordering-frontend:1.0.0`):**

![Docker Hub Backend Repository](screenshots/09-dockerhub-backend.png)

![Docker Hub Frontend Repository](screenshots/09b-dockerhub-frontend.png)

---

### Part B — Kubernetes Deployment (`food-ordering` Namespace)

All manifests reside in [`k8s/`](k8s/):

* [k8s/00-namespace.yaml](k8s/00-namespace.yaml) — `Namespace: food-ordering`
* [k8s/01-configmap.yaml](k8s/01-configmap.yaml) — `ConfigMap: food-config` (`MYSQL_HOST=mysql`, `MYSQL_PORT=3306`, `MYSQL_DATABASE=food`, `SERVER_PORT=8080`, `SPRING_DATASOURCE_URL`)
* [k8s/02-secret.yaml](k8s/02-secret.yaml) — `Secret: mysql-secret` (`MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_ROOT_PASSWORD`)
* [k8s/03-database-pvc.yaml](k8s/03-database-pvc.yaml) — `PersistentVolumeClaim: mysql-pvc` (`1Gi`, `ReadWriteOnce`, bound via `standard` StorageClass)
* [k8s/04-database.yaml](k8s/04-database.yaml) — MySQL 8.0 `Deployment` (mounting `mysql-pvc` at `/var/lib/mysql`, `mysqladmin ping` probes) + `ClusterIP` Service `mysql:3306`
* [k8s/05-backend.yaml](k8s/05-backend.yaml) — Spring Boot `Deployment` (`replicas: 2`, CPU/memory requests & limits, `/health` `startupProbe`, `readinessProbe`, and `livenessProbe`) + `ClusterIP` Service `backend:8080`
* [k8s/06-frontend.yaml](k8s/06-frontend.yaml) — Angular+Nginx `Deployment` (`replicas: 2`, CPU/memory requests & limits, `/` probes) + `NodePort` Service `frontend` (`80:30080`)
* [k8s/07-ingress.yaml](k8s/07-ingress.yaml) — `Ingress: food-ordering-ingress` (`ingressClassName: nginx`) routing `/api` and `/actuator` to `backend:8080` and `/` to `frontend:80`

#### Deployment & Verification Evidence

```bash
kubectl apply -f k8s/
kubectl get all,pvc,ingress -n food-ordering
```

Observed live cluster state:
* `pod/mysql-5dbdf7f645-rfgng`: `1/1 Running` (`pvc/mysql-pvc` `Bound`, `1Gi`, `standard`)
* `pod/backend-8547667b7f-76vjz`, `pod/backend-8547667b7f-kfs94`: `1/1 Running`
* `pod/frontend-68c84cdb64-d52m5`, `pod/frontend-68c84cdb64-j6288`: `1/1 Running`
* `ingress.networking.k8s.io/food-ordering-ingress`: class `nginx`, address `172.19.0.5`, port `80`

Live API & Persistence Verification:
```bash
# Health check (verifies MySQL connection)
curl -sS http://127.0.0.1:8081/health
# {"status":"ok","database":"up"}

# Menu retrieval (via Ingress & NodePort/port-forward)
curl -sS http://127.0.0.1:8082/api/menu
# [{"id":1,"name":"Margherita Pizza","price":249.00},{"id":2,"name":"Veg Burger","price":129.00},{"id":3,"name":"Pasta Alfredo","price":199.00}]

# Place demo order (persisted to MySQL PVC)
curl -sS -X POST http://127.0.0.1:8081/api/orders \
  -H "Content-Type: application/json" \
  -d '{"items":[{"id":1,"name":"Margherita Pizza","price":249}]}'
# {"orderId":"FOOD-1797582043378","items":[{"id":1,"name":"Margherita Pizza","price":249}],"message":"Demo order received"}
```

**Screenshot 1A — Live macOS Terminal Verification (`kubectl get all,pvc,ingress -n food-ordering` & `kubectl get pods,svc -n monitoring`):**

![macOS Terminal Kubernetes Verification](screenshots/01a-terminal-k8s-resources.jpg)

**Screenshot 1B — Kubernetes Resources, PVC, Ingress, Health, API & `/actuator/prometheus` Summary:**

![Kubernetes and API Verification](screenshots/01-k8s-deployment-verification.png)

**Screenshot 2 — Live Angular Frontend (`Campus Eats`) with Menu & Placed Demo Order (`FOOD-1797582364605`):**

![Campus Eats Angular UI](screenshots/02-frontend-ui-order.png)

#### Persistent Storage Verification Across MySQL Pod Replacement

```bash
kubectl rollout restart deployment/mysql -n food-ordering
kubectl rollout status deployment/mysql -n food-ordering
```

* **Original MySQL Pod:** `mysql-5dbdf7f645-rfgng` → **Replacement Pod:** `mysql-689d66fcfb-wtqhb`
* **Bound PersistentVolume in Both Checks:** `pvc-e138e4ec-f745-40e7-8a96-52ebc600e66c` (`1Gi`, `standard`, `ReadWriteOnce`)
* **Result:** All previously placed orders (`FOOD-1797586477221`, `FOOD-1797586474397`, `FOOD-1797582364605`, etc.) remained intact in MySQL and returned via `/api/orders` after the Pod replacement.

**Screenshot 2B — MySQL PVC Order Persistence Before & After `rollout restart`:**

![MySQL PVC Persistence Proof](screenshots/15-mysql-pvc-persistence.png)

---

## Q2. Performance Monitoring, Dashboarding & Alerting (50 Marks)

### Part A — Spring Boot Metrics & Prometheus

The monitoring stack is declaratively defined in [`monitoring/`](monitoring/) and [`prometheus/prometheus.yml`](prometheus/prometheus.yml):
* [monitoring/00-namespace.yaml](monitoring/00-namespace.yaml) — `Namespace: monitoring`
* [monitoring/01-kube-state-metrics.yaml](monitoring/01-kube-state-metrics.yaml) — `kube-state-metrics` for Kubernetes Pod readiness metrics
* [monitoring/01b-prometheus-configmap.yaml](monitoring/01b-prometheus-configmap.yaml) & [prometheus/prometheus.yml](prometheus/prometheus.yml) — Prometheus scrape configuration using `kubernetes_sd_configs` (`role: endpoints`) in namespace `food-ordering` for service `backend` at `/actuator/prometheus`, plus `kube-state-metrics`
* [monitoring/02-prometheus.yaml](monitoring/02-prometheus.yaml) — Prometheus `v2.54.1` Deployment + RBAC + Service (`9090:30090`)
* [monitoring/03-grafana.yaml](monitoring/03-grafana.yaml) — Grafana `11.2.2` Deployment with provisioned `Prometheus` datasource (`uid: prometheus-ds`) + Service (`3000:30300`)

**Screenshot 3A — Spring Boot Actuator Prometheus Endpoint (`/actuator/prometheus`):**

![Spring Boot Actuator Prometheus](screenshots/11-backend-actuator-prometheus.png)

**Screenshot 3B — Prometheus Targets (`food-ordering-spring` 2/2 UP, `kube-state-metrics` 1/1 UP, `prometheus` 1/1 UP):**

![Prometheus Targets UP](screenshots/03-prometheus-targets.png)

#### PromQL Queries Executed & Explained

1. **Query 1 — HTTP Request Rate:**
   ```promql
   sum(rate(http_server_requests_seconds_count[5m]))
   ```
   * **Explanation:** Computes the per-second rate of all HTTP requests handled across all Spring Boot backend Pods over a 5-minute sliding window, summed into total cluster API throughput (`req/s`). Observed up to **`~1.75 req/s`** under load testing.

   ![PromQL Query 1 Request Rate](screenshots/04-promql-query1-request-rate.png)

2. **Query 2 — 95th Percentile HTTP Response Latency:**
   ```promql
   histogram_quantile(
     0.95,
     sum by (le) (
       rate(http_server_requests_seconds_bucket[5m])
     )
   )
   ```
   * **Explanation:** Aggregates the cumulative Micrometer latency histogram buckets (`le`) across all backend Pods over 5 minutes and interpolates the 95th percentile (`p95`) response time in seconds. Baseline traffic stays around **`~0.20s`**, rising to **`~1.98s`** during the controlled latency test.

   ![PromQL Query 2 P95 Latency](screenshots/05-promql-query2-p95-latency.png)

3. **Query 3 — HTTP 5xx Response Rate:**
   ```promql
   sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m]))
   ```
   * **Explanation:** Filters HTTP request counters for server error status codes (`500`–`599`) and computes the aggregate per-second 5xx error rate over 5 minutes. Observed **`~0.03 req/s`** during controlled error injection via `/api/simulate-error`.

   ![PromQL Query 3 5xx Rate](screenshots/06-promql-query3-5xx-rate.png)

4. **Cluster Readiness Check — Backend Pod Readiness via `kube-state-metrics`:**
   ```promql
   sum(kube_pod_status_ready{namespace="food-ordering", pod=~"backend-.*", condition="true"})
   ```
   * **Explanation:** Confirms both replicas of the `backend` Deployment (`2`) are in the `Ready=true` state.

   ![PromQL Pod Readiness](screenshots/12-promql-kube-pod-readiness.png)

---

### Part B — Grafana Dashboard (`Food Ordering Application Performance`)

Exported dashboard JSON: [grafana/food-ordering-dashboard.json](grafana/food-ordering-dashboard.json)

The dashboard includes all 4 required panels backed by the Prometheus datasource (`prometheus-ds`):
1. **HTTP Request Rate (req/s)** (`timeseries`) — `sum(rate(http_server_requests_seconds_count[5m]))`
2. **95th Percentile HTTP Response Latency** (`timeseries`, unit `s`, red threshold line at `1s`) — `histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket[5m])))`
3. **HTTP 5xx Response Rate** (`timeseries`) — `sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m])) or vector(0)`
4. **Backend Pod Availability / Readiness** (`stat`) — `sum(kube_pod_status_ready{namespace="food-ordering", pod=~"backend-.*", condition="true"})` (live value: **`2`**)

**Grafana Prometheus Datasource Configuration (`http://prometheus.monitoring.svc.cluster.local:9090`):**

![Grafana Prometheus Datasource](screenshots/13-grafana-datasource.png)

**Screenshot 7 — Grafana Dashboard (`Food Ordering Application Performance`):**

![Grafana Dashboard](screenshots/07-grafana-dashboard.png)

---

### Part C — Grafana Latency Alert Rule & Controlled Firing Demonstration

Exported alert rule JSON: [grafana/alert-rule.json](grafana/alert-rule.json)

* **Rule Name:** `High Backend P95 Latency (>1s for 2m)`
* **Evaluation Group / Interval:** `food-ordering-latency` / every **`10s`**, pending (`for`) duration **`2m`** (2 consecutive minutes)
* **Query A (P95 Latency):** `histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket[5m])))`
* **Query B (Traffic Rate):** `sum(rate(http_server_requests_seconds_count[5m]))`
* **Condition C (Math Expression with Minimum-Traffic Guard):**
  ```text
  $A > 1 && $B > 0.05
  ```
* **Avoiding False Alerts on Zero/Low Traffic:** Requiring `$B > 0.05` (`> 0.05 req/s`, i.e. at least ~15 requests over 5 minutes) alongside `noDataState: OK` ensures that empty/idle periods (where `histogram_quantile` evaluates to `NaN` or reflects a single cold-start request) cannot trigger false alerts.
* **Controlled Test Verification:** Sending sustained requests with `/api/menu?delayMs=1800` drove `p95` (`$A`) to **`1.98278s`** at **`1.75323 req/s`** (`$B`), transitioning the alert rule cleanly from `Normal` → `Pending` → **`Firing`** after 2 minutes.

**Screenshot 8A — Grafana Alert Rule (`High Backend P95 Latency (>1s for 2m)`) in `Firing` State:**

![Grafana Alert Rule Firing](screenshots/08-grafana-alert-firing.png)

**Screenshot 8B — Grafana Alert State History (`Pending -> Alerting/Firing -> Normal` Recovery):**

![Grafana Alert State History](screenshots/14-grafana-alert-history.png)

---

### GitHub Pull Request Submission Proof

![GitHub Pull Request #8](screenshots/10-github-pr8.png)

---

## Reproduction Steps

```bash
# 1. Deploy application to Kubernetes
kubectl apply -f k8s/
kubectl rollout status deployment/mysql deployment/backend deployment/frontend -n food-ordering

# 2. Deploy monitoring stack (kube-state-metrics, Prometheus, Grafana)
kubectl apply -f monitoring/
kubectl rollout status deployment/kube-state-metrics deployment/prometheus deployment/grafana -n monitoring

# 3. Port-forward services locally
kubectl port-forward -n food-ordering svc/frontend 8081:80 &
kubectl port-forward -n monitoring svc/prometheus 9090:9090 &
kubectl port-forward -n monitoring svc/grafana 3000:3000 &

# 4. Import Grafana dashboard & alert rule (or inspect grafana/*.json)
# Grafana UI: http://127.0.0.1:3000 (admin / admin)
# Prometheus UI: http://127.0.0.1:9090
# Frontend UI: http://127.0.0.1:8081
```
