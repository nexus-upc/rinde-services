# RINDE by NEXUS - Diseño de Arquitectura y Despliegue en Microsoft Azure

**Tarea:** S4-18 — Diseño cloud adaptado a Azure (Sección 5.4.1 del Informe Final)  
**Autor:** Mathias Andree Cárdenas Huamán (`u202316353@upc.edu.pe`)  
**Fecha:** Noviembre 2026  
**Línea base:** Sprint 4 (`rinde-services` y `rinde-apps`, adaptado desde `docs/sprint3/Diseno_Cloud.md`)

---

## 1. Contexto de Adaptación de AWS a Microsoft Azure

En el Sprint 3 (`docs/sprint3/Diseno_Cloud.md`) se planteó un diseño de referencia sobre AWS con énfasis en Multi-AZ y servicios administrados de producción continua. Para el Sprint 4, el equipo decidió ejecutar el despliegue real sobre **Microsoft Azure** aprovechando la suscripción académica **Azure for Students** disponible en el equipo, con una topología optimizada para operar bajo presupuesto controlado (tope de **50 US$ mensuales** con alertas al **50, 80 y 100%**, encendido bajo demanda para pruebas e integración y para la exposición final).

Esta adaptación conserva intactos los principios arquitectónicos de RINDE:
1. **Aislamiento de datos (*Database-per-Service*):** Cada microservicio mantiene su propia base de datos lógica en PostgreSQL sin consultas cruzadas ni compartición de esquemas.
2. **Superficie pública mínima:** Solo el **API Gateway** y las aplicaciones estáticas (**Static Web Apps**) son accesibles desde Internet mediante HTTPS; los microservicios internos y el broker RabbitMQ permanecen restringidos dentro de la red interna del entorno de **Container Apps**.
3. **Privacidad de comprobantes y fotos:** Los archivos de **Azure Blob Storage** permanecen en contenedores estrictamente privados, mediados en lectura y escritura únicamente por `expense` e `incident` previa validación de JWT, empresa (`tenantId`) y rol.
4. **Paridad con el entorno local Docker Compose:** Se mantienen idénticos contratos REST, cabeceras de correlación (`x-correlation-id`) y mensajería **AMQP 0-9-1** sobre RabbitMQ sin reescribir lógica de negocio.

---

## 2. Diagrama de Despliegue en Microsoft Azure

Fuente PlantUML del diagrama en el repositorio: [`./cloud_deployment_diagram_azure.puml`](./cloud_deployment_diagram_azure.puml).

![Diagrama de Despliegue en Microsoft Azure - RINDE by NEXUS](./cloud_deployment_diagram_azure.png)

---

## 3. Servicios Elegidos y Justificación por Driver Arquitectónico

| Servicio / Recurso | Rol en RINDE | Driver Arquitectónico que lo Justifica | Decisión de Configuración y Restricciones |
|---|---|---|---|
| **Azure Container Apps (ACA)** | Ejecución serverless en contenedores de `gateway` y los microservicios backend. | **Desacoplamiento e independencia de despliegue / Eficiencia presupuestaria:** Cada dominio escala, se actualiza y reinicia de forma aislada sin administrar nodos Kubernetes ni VMs, permitiendo escalar o detener el entorno fuera de pruebas y exposición. | Una Container App por servicio (`core`, `iam`, `trip`, `fleet`, `expense`, `incident`, `subscription`, más `settlement` al integrarse `S4-02`) y una para `gateway`. Solo `gateway` expone ingress HTTP externo (puerto `8000` detrás de TLS 443); los demás servicios usan ingress interno exclusivo. |
| **Azure Container Registry (ACR)** | Registro privado de imágenes Docker (`Temurin 21` + Spring Boot 3) construidas desde el repositorio. | **Portabilidad y seguridad en la cadena de despliegue:** Garantiza paridad exacta entre el código validado en `compose.yaml` y las revisiones desplegadas en Container Apps sin depender de registros públicos. | Almacena las imágenes versionadas del `gateway` y cada módulo en `services/*`, consumidas directamente por Container Apps. |
| **Azure Database for PostgreSQL Flexible Server (`Standard_B1ms`)** | Persistencia relacional administrada (PostgreSQL 17) bajo patrón *Database-per-Service*. | **Aislamiento transaccional / Optimización de costo académico:** Usar un único servidor administrado `B1ms` con bases separadas evita pagar múltiples instancias dedicadas mientras preserva el aislamiento estricto de datos y migraciones Flyway por servicio. | Bases lógicas independientes: `rinde` (`core`), `rinde_iam`, `rinde_trip`, `rinde_fleet`, `rinde_expense`, `rinde_incident` y `rinde_subscription` (más `rinde_settlement` al separarse `S4-02`). Conexiones cifradas obligatorias (`SSL`). |
| **Azure Blob Storage (Privado)** | Persistencia de comprobantes de gastos (`services/expense`) y fotos de incidencias (`services/incident`). | **Seguridad y confidencialidad de evidencias (Zero Trust):** Reemplaza al volumen local Docker sin exponer URLs públicas ni firmas SAS directas al navegador o móvil. | Acceso público a nivel de cuenta y contenedor deshabilitado. Activado mediante `RINDE_EVIDENCE_STORAGE_TYPE=azure-blob`, `RINDE_EVIDENCE_BLOB_CONNECTION_STRING` y `RINDE_EVIDENCE_BLOB_CONTAINER`; servido únicamente por los endpoints autenticados `/api/v1/expenses/.../content` y `/api/v1/incidents/.../content`. |
| **Azure Communication Services (Email)** | Envío transaccional de verificación de correo, invitaciones y recuperación de contraseña desde `services/iam`. | **Entregabilidad confiable en la nube sin servidor SMTP propio:** Reemplaza el buzón de demostración local mediante SDK oficial gestionado en Azure. | Activado en `iam` con `RINDE_MAIL_PROVIDER=azure`, `RINDE_ACS_CONNECTION_STRING`, `RINDE_MAIL_SENDER` y `WEB_BASE_URL`. No habilitar el perfil `prod` en `iam` hasta contar con este recurso aprovisionado, ya que `prod` exige correo Azure para arrancar. |
| **RabbitMQ (Contenedor en Container Apps Environment)** | Broker de mensajería asíncrona AMQP 0-9-1 (`rinde.events`) para eventos de viaje, alertas y notificaciones. | **Paridad AMQP 0-9-1 e idempotencia sin reescritura de código:** Azure no provee RabbitMQ como servicio administrado nativo (Azure Service Bus usa AMQP 1.0/API propia), por lo que desplegar RabbitMQ como contenedor interno preserva Spring AMQP, colas, exchanges e idempotencia tal como en local. | Corre dentro del mismo Container Apps Environment (`amqp://rabbitmq:5672`) accesible únicamente por la red interna de los contenedores. |
| **Azure Static Web Apps** | Alojamiento y entrega CDN con HTTPS para el portal web Angular (`apps/web`) y la landing (`apps/landing-page`). | **Rendimiento de acceso y cero mantenimiento de servidores web:** Entrega assets estáticos con TLS automático, baja latencia y fallback SPA nativo para las rutas del router de Angular (`/fleet`, `/drivers`, `/trips/:id`, etc.). | Dos sitios estáticos independientes apuntando las peticiones `/api/v1/**` de `apps/web` hacia la URL HTTPS pública del `gateway` en Container Apps. |
| **Azure Log Analytics Workspace** | Centralización de logs (`stdout`/`stderr`) y métricas operativas del Container Apps Environment. | **Observabilidad distribuida y diagnóstico rápido:** Unifica registros de todos los microservicios y el gateway, permitiendo filtrar fallas o trazas de negocio por `x-correlation-id`. | Vinculado directamente al Container Apps Environment; captura errores, latencias HTTP y arranques de Flyway sin exponer credenciales en consola. |
| **Firebase Cloud Messaging (FCM — Externo a Azure)** | Envío de notificaciones push hacia el APK Android (`apps/mobile`) al asignar viajes y eventos operativos. | **Notificación móvil nativa en tiempo real:** Azure no reemplaza directamente el canal push de Android (Google Play Services), por lo que se integra FCM desde `services/core` manteniendo la arquitectura de nube centrada en Azure. | Configurado en `services/core` con `RINDE_PUSH_PROVIDER=fcm` y `RINDE_FCM_CREDENTIALS_JSON` inyectado como secreto fuera del repositorio. |

---

## 4. Topología de Servicios, Puertos y Variables de Entorno Clave

| Contenedor / App | Puerto Interno | Exposición en Azure | Base de Datos en Flexible Server | Integraciones Específicas en Azure / Externas |
|---|---:|---|---|---|
| **gateway** | `8000` | **Externa (HTTPS 443)** | — | Enruta hacia `core`, `iam`, `trip`, `fleet`, `expense`, `incident` y `subscription` por red interna de ACA; CORS restringido al dominio de Static Web Apps. |
| **core** | `8080` | Interna | `rinde` | Consume `iam`, `trip`, `fleet`, `expense`, `incident` y RabbitMQ; envía push vía `RINDE_PUSH_PROVIDER=fcm` + `RINDE_FCM_CREDENTIALS_JSON`. |
| **iam** | `8081` | Interna | `rinde_iam` | Correo vía `RINDE_MAIL_PROVIDER=azure`, `RINDE_ACS_CONNECTION_STRING`, `RINDE_MAIL_SENDER` y `WEB_BASE_URL` apuntando a Static Web Apps. |
| **trip** | `8082` | Interna | `rinde_trip` | Valida unidades/conductores contra `fleet` y publica eventos de viaje hacia RabbitMQ. |
| **fleet** | `8083` | Interna | `rinde_fleet` | Consume eventos de `trip` en RabbitMQ (idempotencia en esquema `fleet`) y consulta a `trip` e `incident` por HTTP interno para el historial unificado (`TRIP_SERVICE_URL`, `INCIDENT_SERVICE_URL`). |
| **expense** | `8084` | Interna | `rinde_expense` | Almacena comprobantes en Azure Blob (`RINDE_EVIDENCE_STORAGE_TYPE=azure-blob`, `RINDE_EVIDENCE_BLOB_CONNECTION_STRING`, `RINDE_EVIDENCE_BLOB_CONTAINER`). |
| **incident** | `8085` | Interna | `rinde_incident` | Almacena fotos de incidencias en Azure Blob (`RINDE_EVIDENCE_STORAGE_TYPE=azure-blob`, `RINDE_EVIDENCE_BLOB_CONNECTION_STRING`, `RINDE_EVIDENCE_BLOB_CONTAINER`). |
| **subscription** | `8087` | Interna | `rinde_subscription` | Gestiona planes, límites por empresa y webhooks de facturación. |
| **rabbitmq** | `5672` | Interna | — | Broker interno dentro del mismo Container Apps Environment (`rinde.events`). |

> **Nota de transición (`S4-02`):** Cuando se integre la separación del microservicio `services/settlement` (puerto `8086`), se añadirá su Container App interna dedicada con base `rinde_settlement` en el mismo PostgreSQL Flexible Server y su enrutamiento en `gateway`.

---

## 5. Seguridad, Conectividad Móvil y Control de Costos Académicos

1. **Gestión de Secretos sin Exposición en Código:**
   Todas las credenciales (`POSTGRES_PASSWORD`, `JWT_SECRET`, `RINDE_PLATFORM_JWT_SECRET`, `RINDE_ACS_CONNECTION_STRING`, `RINDE_EVIDENCE_BLOB_CONNECTION_STRING`, `RINDE_FCM_CREDENTIALS_JSON`, credenciales de RabbitMQ y secreto de webhooks) se registran como **Secretos de Azure Container Apps** en el despliegue manual/CLI (`S4-16`), nunca en archivos `.env` versionados ni en capturas del portal.
2. **Cliente Android (`apps/mobile`):**
   El APK en variante `release` bloquea tráfico HTTP en claro (`cleartextTrafficPermitted="false"` en `network_security_config.xml`), consumiendo exclusivamente la URL HTTPS del `gateway` en Azure Container Apps y recibiendo notificaciones vía FCM sin guardar secretos de Firebase en Git (`app/google-services.json` permanece ignorado localmente).
3. **Política de Costos y Presupuesto (`Azure for Students`):**
   - No se incluyen cifras de facturación mensual estimadas sin verificación directa en la calculadora oficial de Azure; el control financiero se apoya en la cuota académica **Azure for Students** con un presupuesto de **50 US$ mensuales** y **alertas configuradas al 50, 80 y 100%**.
   - Para evitar consumo continuo innecesario fuera de ventanas de validación, el servidor PostgreSQL Flexible Server `Standard_B1ms` y las aplicaciones de Container Apps se mantienen encendidas únicamente durante las pruebas de integración (`S4-16`) y la sustentación del Trabajo Final.

---

## 6. Orden de Creación de Servicios y Despliegue en Azure (`S4-16`)

Para la prueba inicial con `develop` y el despliegue conjunto en la cuenta **Azure for Students**, los recursos se aprovisionan estrictamente en este orden de dependencias:

1. **Grupo de Recursos y Presupuesto:** Crear el *Resource Group* (`rinde-rg`) y configurar el presupuesto de **50 US$ mensuales** con alertas al **50, 80 y 100%**.
2. **Azure Log Analytics Workspace:** Crear el workspace base donde se recolectará la salida de todo el entorno de contenedores.
3. **Azure Container Registry (ACR):** Crear el registro privado e iniciar sesión para alojar las imágenes Docker del repositorio `rinde-services`.
4. **Azure Database for PostgreSQL Flexible Server (`Standard_B1ms`):** Aprovisionar la instancia con SSL requerido, habilitar acceso desde servicios de Azure y crear las bases independientes: `rinde`, `rinde_iam`, `rinde_trip`, `rinde_fleet`, `rinde_expense`, `rinde_incident` y `rinde_subscription` *(y `rinde_settlement` al integrarse `S4-02`)*.
5. **Azure Storage Account (Blob Storage privado):** Crear la cuenta con acceso público deshabilitado y sus contenedores privados para comprobantes de `expense` e incidencias de `incident`.
6. **Azure Communication Services (Email):** Aprovisionar el recurso de comunicación y dominio remitente para obtener `RINDE_ACS_CONNECTION_STRING` y `RINDE_MAIL_SENDER`.
7. **Azure Container Apps Environment:** Crear el entorno conectado al **Log Analytics Workspace** del paso 2.
8. **Construcción y subida de imágenes a ACR (`build & push`):** Compilar y subir `gateway`, `iam`, `core`, `trip`, `fleet`, `expense`, `incident` y `subscription`.
9. **Contenedor interno de RabbitMQ:** Desplegar `rabbitmq` dentro del Container Apps Environment con **ingress TCP interno en puerto `5672`** (sin exposición externa).
10. **Container Apps de microservicios (todas con ingress HTTP interno exclusivo):**
    1. **`iam` (`8081`):** Desplegar primero porque los demás servicios validan tokens/cuentas contra `IAM_SERVICE_URL`. *(Iniciar con `RINDE_MAIL_PROVIDER=demo` si se prueba sin correo real, o con `RINDE_MAIL_PROVIDER=azure` una vez listo el paso 6; no activar el perfil `prod` en `iam` hasta verificar ACS).*
    2. **`fleet` (`8083`)** y **`trip` (`8082`):** `fleet` apunta a `IAM_SERVICE_URL`, `TRIP_SERVICE_URL` e `INCIDENT_SERVICE_URL`; `trip` apunta a `IAM_SERVICE_URL` y `FLEET_SERVICE_URL`.
    3. **`expense` (`8084`)** e **`incident` (`8085`):** Configurar `RINDE_EVIDENCE_STORAGE_TYPE=azure-blob`, `RINDE_EVIDENCE_BLOB_CONNECTION_STRING`, `RINDE_EVIDENCE_BLOB_CONTAINER` y las URLs internas hacia `iam`, `trip` y `fleet`.
    4. **`subscription` (`8087`):** Configurar `IAM_SERVICE_URL`, `FLEET_SERVICE_URL` y secreto de webhook.
    5. **`core` (`8080`):** Apuntar a `IAM_SERVICE_URL`, `TRIP_SERVICE_URL`, `FLEET_SERVICE_URL`, `EXPENSE_SERVICE_URL`, `INCIDENT_SERVICE_URL`, RabbitMQ y, si corresponde, `RINDE_PUSH_PROVIDER=fcm` con `RINDE_FCM_CREDENTIALS_JSON`.
11. **Container App de `gateway` (`8000`, ingress HTTP externo HTTPS):** Único componente backend expuesto a Internet, enrutando hacia las URLs internas de los 7 microservicios.
12. **Azure Static Web Apps (`apps/web` y `apps/landing-page`):** Publicar ambos frontends apuntando `apps/web` hacia la URL HTTPS pública del `gateway`; acto seguido, actualizar `WEB_BASE_URL` en `iam` y los orígenes CORS permitidos en `gateway`.
13. **Prueba de punta a punta:** Verificar `/actuator/health` en `gateway`, ejecutar `scripts/seed-demo.ps1` contra la URL pública y validar flujo completo en web, Postman y Android.
