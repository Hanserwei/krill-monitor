package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.serialization.ContentConvertException
import io.ktor.serialization.kotlinx.json.json
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

fun createKrillClient(): HttpClient = HttpClient(OkHttp) {
    configureKrillClient()
    engine {
        config { retryOnConnectionFailure(false) }
    }
}

internal fun HttpClientConfig<*>.configureKrillClient() {
    followRedirects = false
    expectSuccess = false
    defaultRequest {
        url("https://www.krill-code.com/")
        headers.append(HttpHeaders.Accept, ContentType.Application.Json.toString())
    }
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        requestTimeoutMillis = 15_000
        socketTimeoutMillis = 15_000
    }
    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true })
    }
}

internal suspend inline fun <reified T> request(
    execute: suspend () -> HttpResponse,
): KrillResult<T> = try {
    val response = execute()
    when {
        response.status.isSuccess() -> KrillResult.Success(response.body<T>())
        response.status == HttpStatusCode.Unauthorized -> KrillResult.Failure(KrillError.Unauthorized)
        response.status == HttpStatusCode.TooManyRequests -> {
            val delay = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull()?.takeIf { it >= 0 }
            KrillResult.Failure(KrillError.RateLimited((delay ?: 60).seconds))
        }
        else -> KrillResult.Failure(KrillError.Http(response.status.value))
    }
} catch (_: IOException) {
    KrillResult.Failure(KrillError.Offline)
} catch (_: NoTransformationFoundException) {
    KrillResult.Failure(KrillError.InvalidResponse)
} catch (_: ContentConvertException) {
    KrillResult.Failure(KrillError.InvalidResponse)
} catch (_: SerializationException) {
    KrillResult.Failure(KrillError.InvalidResponse)
}
