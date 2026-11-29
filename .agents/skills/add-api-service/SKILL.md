---
name: add-api-service
description: Reference for an explicitly authorized HTTP feature using Ktor DTOs, an API service, a concrete repository and a ViewModel. Huddle's current offline nearby and canvas work does not need HTTP. Removed AI, authentication and cloud helpers must not be restored as scaffolding.
---

# Add an explicitly authorized API service

Huddle's current product is accountless and offline. Native nearby messages are not HTTP requests.
Use this reference only when the user explicitly chooses a feature that needs a remote API. Keep
existing local editing and native sharing independent of that service. A generic request to build
or improve Huddle does not authorize adding a backend, account or AI provider.

The starter's `AiTransport`, provider services, Firebase interceptors and configured HTTP factory
were removed. Do not assume they exist or recreate them incidentally. If an external service is in
scope, inspect current dependencies and inject only the client/configuration needed for that feature.

Paths below are under `MobileApp/shared/src/commonMain/kotlin/com/kotlinfoundation/koko/`.

## 1. DTOs at the data boundary

Use `*Request` and `*Response` suffixes under `data/source/remote/request/` and `response/`.
Serialized wire fields use `@SerialName`. Services return raw DTOs; repositories map them into
domain values and own `Result` boundaries.

```kotlin
@Serializable
data class JobResponse(
    @SerialName("id") val id: String,
    @SerialName("title") val title: String,
) {
    fun asDomain(): Job = Job(id = id, title = title)
}
```

## 2. A small API service

Inject a configured Ktor `HttpClient`; configure the endpoint, serialization, authentication and
timeouts for the approved API rather than relying on removed starter initialization.

```kotlin
class JobApiService(private val httpClient: HttpClient) {
    suspend fun getJobs(request: GetJobsRequest): GetJobsResponse =
        httpClient.post("/jobs") { setBody(request) }.body()
}
```

Let exceptions propagate to the repository. Do not embed provider secrets in client code or logs.
External deployment and service-setting changes need authorization for those actions.

## 3. A concrete repository

Inject the service and `BackgroundExecutor`. It preserves coroutine cancellation and turns other
exceptions into `Result.failure`, so avoid redundant catch/wrap layers and pass-through use cases.

```kotlin
class JobRepository(
    private val jobApiService: JobApiService,
    private val backgroundExecutor: BackgroundExecutor,
) {
    suspend fun getJobs(page: Int, limit: Int): Result<List<Job>> =
        backgroundExecutor.execute {
            val response = jobApiService.getJobs(GetJobsRequest(page, limit))
            Result.success(response.asDomain())
        }
}
```

The orchestrator registers the approved dependencies in the existing Koin modules. Do not add an
interface unless multiple live implementations need it.

## 4. ViewModel integration and verification

Call the repository from a ViewModel coroutine and map its result into immutable UI state.
Keep composables as rendering plus typed events; preserve cancellation and define useful offline
behavior without making Huddle's existing local/native flow depend on the server.

Use Ktor `MockEngine` in `shared/src/commonTest/` for response, failure and cancellation behavior.
Unit tests do not call a live service. Run the native `run-quality-gates` workflow before completion.

Cloud synchronization, authentication and AI generation remain separate product decisions.
`sync-data-firebase`, `setup-firebase` and `integrate-web-proxy` are dormant starter references;
their presence does not authorize those features or restore their old files/configuration.
