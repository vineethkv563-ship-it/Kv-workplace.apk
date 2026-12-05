package com.example.data.remote

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

interface OfficeOsApiService {

    @GET("api/v1/health")
    suspend fun checkHealth(): Response<HealthResponseDto>

    @POST("api/v1/company/verify")
    suspend fun verifyCompanyCode(
        @Body request: CompanyVerifyRequestDto
    ): Response<CompanyVerifyResponseDto>

    @GET("api/v1/company/status/{companyCode}")
    suspend fun getCompanyStatus(
        @Path("companyCode") companyCode: String
    ): Response<CompanyStatusResponseDto>

    @POST("api/v1/company/device-register")
    suspend fun registerCompanyDevice(
        @Body request: CompanyDeviceRegisterRequestDto,
        @Header("Authorization") bearerToken: String? = null
    ): Response<CompanyDeviceRegisterResponseDto>

    @GET("api/v1/admin/organizations")
    suspend fun listAdminOrganizations(
        @Header("Authorization") bearerToken: String
    ): Response<AdminOrganizationsListResponseDto>

    @POST("api/v1/admin/organizations")
    suspend fun createAdminOrganization(
        @Header("Authorization") bearerToken: String,
        @Body request: CreateAdminOrganizationRequestDto
    ): Response<AdminOrganizationMutationResponseDto>

    @PATCH("api/v1/admin/organizations/{companyId}/status")
    suspend fun toggleAdminOrganizationStatus(
        @Header("Authorization") bearerToken: String,
        @Path("companyId") companyId: String,
        @Body request: ToggleOrganizationStatusRequestDto
    ): Response<AdminOrganizationMutationResponseDto>

    @GET("api/v1/app/version-check")
    suspend fun checkAppVersion(
        @Query("currentVersion") currentVersion: String,
        @Query("deviceModel") deviceModel: String,
        @Query("androidVersion") androidVersion: String,
        @Header("Authorization") bearerToken: String? = null,
        @Query("currentVersionCode") currentVersionCode: Int? = null
    ): Response<AppVersionCheckResponseDto>

    @POST("api/v1/auth/login")
    suspend fun login(@Body request: LoginRequestDto): Response<LoginResponseDto>

    @POST("api/v1/auth/logout")
    suspend fun logout(
        @Header("Authorization") bearerToken: String
    ): Response<Map<String, Any>>

    @POST("api/v1/sync/batch")
    suspend fun syncBatch(
        @Header("Authorization") bearerToken: String,
        @Body payload: SyncBatchRequestDto
    ): Response<SyncBatchResponseDto>

    @GET("api/v1/central/sync/bundle")
    suspend fun fetchCentralSyncBundle(
        @Header("Authorization") bearerToken: String,
        @Query("companyId") companyId: String? = null
    ): Response<CentralSyncBundleResponseDto>

    @POST("api/v1/central/supervisor-shift-reports")
    suspend fun submitSupervisorShiftReport(
        @Header("Authorization") bearerToken: String,
        @Body payload: CentralSupervisorShiftReportDto
    ): Response<CentralSupervisorShiftReportDto>
}

object OfficeOsApiFactory {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    fun normalizeBaseUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim()
        if (trimmed.isBlank()) {
            return if (com.example.BuildConfig.DEBUG) "http://10.0.2.2:4000/" else "https://localhost/"
        }
        val withScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> {
                if (com.example.BuildConfig.DEBUG) {
                    trimmed
                } else {
                    "https://" + trimmed.substring(7)
                }
            }
            else -> "https://$trimmed"
        }
        return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
    }

    fun create(baseUrl: String): OfficeOsApiService {
        val safeBaseUrl = runCatching {
            normalizeBaseUrl(baseUrl)
        }.getOrDefault(if (com.example.BuildConfig.DEBUG) "http://10.0.2.2:4000/" else "https://localhost/")

        val logging = HttpLoggingInterceptor().apply {
            redactHeader("Authorization")
            redactHeader("Cookie")
            level = if (com.example.BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }

        val okHttp = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()

        return Retrofit.Builder()
            .baseUrl(safeBaseUrl)
            .client(okHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(OfficeOsApiService::class.java)
    }
}
