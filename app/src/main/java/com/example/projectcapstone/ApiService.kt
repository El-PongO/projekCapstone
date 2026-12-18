package com.example.projectcapstone

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.content.FileProvider
import org.json.JSONObject
import retrofit2.HttpException
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull

class ApiError(message: String, val unauthorized: Boolean = false) : IOException(message)

data class SavedDownload(val path: String, val uri: Uri)

object ApiService {
    // Di sini hanya pemanggilan WebService; tidak membuat HttpURLConnection manual.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Client-side metadata cache so Upline can display real Client Names and act on Downline deals
    // without modifying the backend API.
    private val projectIdToClientName = java.util.concurrent.ConcurrentHashMap<Long, String>()
    private val projectCodeToClientName = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val agentCodeToClientName = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val roleTokens = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val agentCodeTokens = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val localStatusOverrides = java.util.concurrent.ConcurrentHashMap<Long, String>()
    private val localValueOverrides = java.util.concurrent.ConcurrentHashMap<Long, Double>()

    private fun metaPrefs() = App.appContext?.getSharedPreferences("integra_project_meta", Context.MODE_PRIVATE)

    private fun isAnonymizedOrCode(name: String?): Boolean {
        if (name.isNullOrBlank()) return true
        val trimmed = name.trim()
        if (trimmed.startsWith("Project ", ignoreCase = true)) return true
        if (trimmed.startsWith("Team Commission", ignoreCase = true)) return true
        if (trimmed.matches(Regex("^(DNL|UPL|ADM)-\\d+.*", RegexOption.IGNORE_CASE))) return true
        return false
    }

    // Token tidak boleh disimpan lintas akun/role untuk mengakses proyek orang lain.
    fun rememberSessionToken(role: String, agentCode: String, token: String) {
        // Hapus token lama milik akun lain dari versi aplikasi sebelumnya.
        val prefs = metaPrefs() ?: return
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith("tok_role_") || it.startsWith("tok_code_") ||
            it.startsWith("cid_") || it.startsWith("ccode_") || it.startsWith("cagent_") }
            .forEach { editor.remove(it) }
        editor.apply()
        roleTokens.clear()
        agentCodeTokens.clear()
        projectIdToClientName.clear()
        projectCodeToClientName.clear()
        agentCodeToClientName.clear()
    }

    // Tidak menyimpan identitas klien lintas akun; data hanya berasal dari endpoint berizin.
    fun rememberProjectClient(projectId: Long, projectCode: String? = null,
                              agentCode: String? = null, clientName: String?) = Unit

    fun resolveClientName(
        rawClientName: String?, projectId: Long = 0L,
        projectCode: String? = null, agentCode: String? = null
    ): String {
        // Jangan menggunakan cache dari akun yang login sebelumnya untuk memulihkan data privat.
        if (!rawClientName.isNullOrBlank()) return rawClientName
        return "Project ${projectCode ?: agentCode ?: projectId}"
    }

    private fun candidateTokens(primaryToken: String): List<String> = listOf(primaryToken)

    private fun errorMessage(error: Exception): ApiError {
        if (error is HttpException) {
            val body = runCatching { error.response()?.errorBody()?.string() }.getOrNull().orEmpty()
            val message = runCatching { JSONObject(body).optString("error") }.getOrNull()
                ?.ifBlank { null } ?: "HTTP ${error.code()}"
            return ApiError(message, unauthorized = error.code() == 401)
        }
        return ApiError(error.message ?: "Connection failed")
    }

    private val sentFcmTokens = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun registerFcmDeviceToken(token: String) {
        val ctx = App.appContext ?: return
        PushNotificationHelper.obtainDeviceFcmToken(ctx) { fcmToken ->
            sendFcmTokenToBackend(token, fcmToken)
        }
    }

    private fun sendFcmTokenToBackend(jwt: String, fcmToken: String) {
        if (fcmToken.isBlank() || sentFcmTokens[jwt] == fcmToken) return
        scope.launch {
            runCatching {
                App.retrofitService.registerDeviceToken(
                    "Bearer $jwt", RegisterDeviceTokenRequest(fcmToken = fcmToken)
                )
            }.onSuccess {
                sentFcmTokens[jwt] = fcmToken
                Log.d("IntegraFCM", "Device token registered with the backend")
            }.onFailure { error ->
                Log.e("IntegraFCM", "Failed to register token: ${error.message}")
            }
        }
    }

    /** Dipanggil saat FCM melakukan token rotation. */
    fun registerRefreshedFcmToken(fcmToken: String) {
        val ctx = App.appContext ?: return
        val session = SessionStore(ctx).restore() ?: return
        sendFcmTokenToBackend(session.token, fcmToken)
    }

    /** Best-effort: kosongkan mapping FCM di backend saat logout. */
    fun unregisterFcmDeviceToken(jwt: String) {
        sentFcmTokens.remove(jwt)
        val ctx = App.appContext ?: return
        scope.launch {
            runCatching {
                App.retrofitService.registerDeviceToken(
                    "Bearer $jwt", RegisterDeviceTokenRequest(fcmToken = "")
                )
            }.onFailure { error ->
                Log.w("IntegraFCM", "Failed to unregister device: ${error.message}")
            }
            PushNotificationHelper.deleteLocalFcmToken(ctx)
        }
    }

    fun syncFcmAndPollNotifications(token: String, userKey: String) {
        val ctx = App.appContext ?: return
        // Registrasi token hanya bila belum berhasil untuk session ini.
        if (!sentFcmTokens.containsKey(token)) registerFcmDeviceToken(token)
        scope.launch {
            runCatching {
                val notifs = App.retrofitService.getNotifications("Bearer $token")
                PushNotificationHelper.dispatchUnreadNotifications(ctx, userKey, notifs)
            }
        }
    }

    fun login(identifier: String, password: String, done: (Result<LoginSession>) -> Unit) {
        scope.launch {
            if (BuildConfig.DEBUG) Log.d("IntegraLogin", "LOGIN_START")
            val result = try {
                val response = App.retrofitService.login(LoginRequest(identifier, password))
                rememberSessionToken(response.user.role, response.user.agentCode, response.token)
                registerFcmDeviceToken(response.token)
                if (BuildConfig.DEBUG) Log.d("IntegraLogin", "LOGIN_OK role=${response.user.role}")
                Result.success(LoginSession(response.token, response.user))
            } catch (error: Exception) {
                if (BuildConfig.DEBUG) {
                    Log.e("IntegraLogin", "LOGIN_FAILED ${error.javaClass.simpleName}: ${error.message}", error)
                }
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun dashboard(token: String, done: (Result<DashboardData>) -> Unit) {
        scope.launch {
            val result = try {
                val response = App.retrofitService.getDashboard("Bearer $token")
                Result.success(DashboardData(response.stats, response.recentProjects))
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun performance(token: String, done: (Result<PerformanceData>) -> Unit) {
        scope.launch {
            val result = try {
                val response = App.retrofitService.getPerformance("Bearer $token")
                Result.success(PerformanceData(
                    totalSales = response.stats.totalSales,
                    totalIncome = response.stats.totalIncome,
                    sales = response.sales,
                    income = response.income,
                    totalDealsMade = response.stats.totalDealsMade,
                    monthlyCut = response.stats.monthlyCut
                ))
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    data class DownlineHomePayload(
        val dashboard: DownlineDashboardResponse,
        val monthlyCut: Double,
        val totalIncome: Double,
        val upline: UplineInfo?,
        val notifications: List<NotificationDto>
    )

    fun downlineHome(token: String, done: (Result<DownlineHomePayload>) -> Unit) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val dash = App.retrofitService.getDownlineDashboard(bearer)
                val perf = runCatching { App.retrofitService.getPerformance(bearer) }.getOrNull()
                val notifs = runCatching { App.retrofitService.getNotifications(bearer) }.getOrDefault(emptyList())
                App.appContext?.let { PushNotificationHelper.dispatchUnreadNotifications(it, "downline_${token.takeLast(8)}", notifs) }
                val uplineExtra = if (dash.upline == null) {
                    runCatching { App.retrofitService.getMyUplineInfo(bearer).upline }.getOrNull()
                } else {
                    dash.upline
                }
                val cut = when {
                    perf != null && perf.stats.monthlyCut > 0 -> perf.stats.monthlyCut
                    dash.summary.myCommission > 0 -> dash.summary.myCommission
                    perf != null -> perf.stats.totalIncome
                    else -> 0.0
                }
                Result.success(
                    DownlineHomePayload(
                        dashboard = dash,
                        monthlyCut = cut,
                        totalIncome = perf?.stats?.totalIncome ?: dash.summary.myCommission,
                        upline = uplineExtra,
                        notifications = notifs
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun resolveActiveToken(explicitToken: String? = null, roleHint: String? = null): String? {
        if (!explicitToken.isNullOrBlank()) return explicitToken
        return App.appContext?.let { SessionStore(it).restore()?.token }
    }

    fun fetchNotifications(
        token: String? = null,
        roleHint: String? = null,
        done: (Result<List<NotificationDto>>) -> Unit
    ) {
        scope.launch {
            val result = try {
                val activeTok = resolveActiveToken(token, roleHint)
                    ?: throw IOException("No active session token")
                val notifs = App.retrofitService.getNotifications("Bearer $activeTok")
                App.appContext?.let {
                    PushNotificationHelper.dispatchUnreadNotifications(
                        it,
                        "${roleHint ?: "user"}_${activeTok.takeLast(8)}",
                        notifs
                    )
                }
                Result.success(notifs)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun markNotificationRead(token: String? = null, notificationId: Long, done: (Result<Boolean>) -> Unit = {}) {
        scope.launch {
            val result = try {
                val activeTok = resolveActiveToken(token)
                if (!activeTok.isNullOrBlank() && notificationId > 0) {
                    App.retrofitService.markNotificationRead("Bearer $activeTok", notificationId)
                }
                Result.success(true)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun markAllNotificationsRead(
        token: String? = null,
        roleHint: String? = null,
        done: (Result<Boolean>) -> Unit = {}
    ) {
        scope.launch {
            val result = try {
                val activeTok = resolveActiveToken(token, roleHint)
                if (!activeTok.isNullOrBlank()) {
                    App.retrofitService.markAllNotificationsRead("Bearer $activeTok")
                }
                Result.success(true)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    data class CrmProjectItem(
        val project: ProjectDto,
        val productName: String,
        val details: String? = null
    )

    data class DownlineCrmPayload(
        val totalPotentialValue: Double,
        val numberOfClients: Int,
        val activeProjects: List<CrmProjectItem>,
        val dealProjects: List<CrmProjectItem>,
        val droppedProjects: List<CrmProjectItem>,
        val masterItems: List<MasterItemDto>
    )

    fun downlineCrm(token: String, done: (Result<DownlineCrmPayload>) -> Unit) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val prof = runCatching { App.retrofitService.getProfile(bearer) }.getOrNull()
                val projects = App.retrofitService.getProjects(bearer)
                val masterItems = runCatching { App.retrofitService.getItems(bearer) }.getOrDefault(emptyList())
                val itemMap = masterItems.associateBy { it.id }

                val enriched = projects.map { proj ->
                    rememberProjectClient(
                        projectId = proj.id,
                        projectCode = proj.projectCode,
                        agentCode = proj.agentCode ?: prof?.agentCode,
                        clientName = proj.clientName
                    )
                    val detail = runCatching {
                        App.retrofitService.getProjectDetail(bearer, proj.id)
                    }.getOrNull()
                    val firstItemId = detail?.items?.firstOrNull()?.itemId
                    val prodName = when {
                        firstItemId != null && itemMap.containsKey(firstItemId) ->
                            itemMap[firstItemId]?.itemName ?: "General Program"
                        masterItems.isNotEmpty() ->
                            masterItems.first().itemName
                        else -> "Nursery Program"
                    }
                    val lastActivity = detail?.activities?.firstOrNull()?.activityDescription
                    val effectiveStatus = localStatusOverrides[proj.id] ?: proj.status
                    val effectiveVal = localValueOverrides[proj.id] ?: proj.dealValue
                    CrmProjectItem(
                        project = proj.copy(status = effectiveStatus, dealValue = effectiveVal),
                        productName = prodName,
                        details = lastActivity
                    )
                }

                val active = enriched.filter { it.project.status == "follow_up" }
                val deals = enriched.filter { it.project.status == "deal" }
                val dropped = enriched.filter { it.project.status == "no_deal" || it.project.status == "cancelled" }

                // Total Potential Value strictly sums ONLY the active (follow_up) deals
                val potentialValue = active.sumOf { it.project.dealValue }

                val uniqueClients = projects.map { p ->
                    p.clientId?.let { "id-$it" } ?: p.clientName.trim().lowercase()
                }.distinct().size

                Result.success(
                    DownlineCrmPayload(
                        totalPotentialValue = potentialValue,
                        numberOfClients = uniqueClients,
                        activeProjects = active,
                        dealProjects = deals,
                        droppedProjects = dropped,
                        masterItems = masterItems
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun projectDetail(token: String, projectId: Long, done: (Result<ProjectDetailResponse>) -> Unit) {
        scope.launch {
            val result = try {
                val res = App.retrofitService.getProjectDetail("Bearer $token", projectId)
                Result.success(res)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun updateProjectStatus(
        token: String, projectId: Long, status: String, reason: String?,
        done: (Result<ProjectDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(App.retrofitService.updateProjectStatus(
                    "Bearer $token", projectId, UpdateStatusRequest(status = status, reason = reason)
                ))
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun counterOffer(
        token: String, projectId: Long, newDealValue: Double, notes: String,
        done: (Result<ProjectDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(App.retrofitService.counterOffer(
                    "Bearer $token", projectId,
                    CounterOfferRequest(newDealValue = newDealValue, notes = notes)
                ))
            } catch (error: Exception) { Result.failure(errorMessage(error)) }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun requestDealApproval(token: String, projectId: Long, done: (Result<ApprovalDto>) -> Unit) {
        scope.launch {
            val result = try {
                Result.success(App.retrofitService.requestDealApproval("Bearer $token", projectId))
            } catch (error: Exception) { Result.failure(errorMessage(error)) }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun getMasterItems(token: String, done: (Result<List<MasterItemDto>>) -> Unit) {
        scope.launch {
            val result = try {
                val items = App.retrofitService.getItems("Bearer $token")
                Result.success(items)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun createNewProposalDeal(
        token: String,
        clientName: String,
        clientAddress: String,
        clientEmail: String,
        clientPhone: String,
        selectedItem: MasterItemDto?,
        productTypeName: String,
        isDirectDeal: Boolean,
        firstOffer: Double,
        productDetails: String,
        done: (Result<ProjectDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val prof = runCatching { App.retrofitService.getProfile(bearer) }.getOrNull()
                val safePhone = clientPhone.trim().ifBlank { "0800000000" }.take(20)
                val safeEmail = clientEmail.trim().ifBlank { null }?.take(100)
                val safeAddress = clientAddress.trim().ifBlank { null }?.take(3000)

                // 1. Create Client in `clients` table (if supported)
                val createdClient = runCatching {
                    val clientCode = "CL-${System.currentTimeMillis().toString(36).uppercase()}"
                    App.retrofitService.createClient(
                        bearer,
                        ClientCreateRequest(
                            clientCode = clientCode,
                            clientName = clientName.trim(),
                            phoneNumber = safePhone,
                            email = safeEmail,
                            address = safeAddress
                        )
                    )
                }.getOrNull()

                // 2. Create Project in `projects` + `project_items` tables
                val projectItems = if (selectedItem != null && selectedItem.id > 0) {
                    listOf(ProjectItemInput(itemId = selectedItem.id, quantity = 1, price = firstOffer))
                } else {
                    emptyList()
                }

                val createdProject = App.retrofitService.createProject(
                    bearer,
                    CreateProjectRequest(
                        clientId = createdClient?.id,
                        clientName = clientName.trim(),
                        clientPhone = safePhone,
                        clientEmail = safeEmail,
                        dealValue = firstOffer,
                        items = projectItems
                    )
                )

                rememberProjectClient(
                    projectId = createdProject.id,
                    projectCode = createdProject.projectCode,
                    agentCode = createdProject.agentCode ?: prof?.agentCode,
                    clientName = clientName.trim()
                )

                // 3. Create Proposal PDF & Record in `proposals` + `proposal_items` tables
                val propItemName = productTypeName.ifBlank { selectedItem?.itemName ?: "Project Package" }
                runCatching {
                    App.retrofitService.createProposal(
                        bearer,
                        createdProject.id,
                        CreateProposalRequest(
                            title = "Proposal ${clientName.trim()}",
                            items = listOf(
                                ProposalItemInput(
                                    itemId = selectedItem?.id?.takeIf { it > 0 },
                                    itemName = propItemName,
                                    description = productDetails.trim().ifBlank { null },
                                    quantity = 1,
                                    unitPrice = firstOffer
                                )
                            )
                        )
                    )
                }

                // 4. If Direct Deal selected, advance stage & submit Deal Approval request
                if (isDirectDeal && firstOffer > 0) {
                    runCatching {
                        App.retrofitService.updateProjectStage(
                            bearer,
                            createdProject.id,
                            UpdateStageRequest(stage = "proposal_sent")
                        )
                    }
                    runCatching {
                        App.retrofitService.requestDealApproval(bearer, createdProject.id)
                    }
                }

                Result.success(createdProject)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun getProfile(token: String, done: (Result<UserProfileDto>) -> Unit) {
        scope.launch {
            val result = try {
                Result.success(App.retrofitService.getProfile("Bearer $token"))
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun updateProfile(
        token: String,
        name: String,
        phoneNumber: String,
        done: (Result<UserProfileDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(
                    App.retrofitService.updateProfile(
                        "Bearer $token",
                        UpdateProfileRequest(
                            name = name.trim().ifBlank { null },
                            phoneNumber = phoneNumber.trim().ifBlank { null }
                        )
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun changePassword(
        token: String,
        oldPassword: String,
        newPassword: String,
        done: (Result<Unit>) -> Unit
    ) {
        scope.launch {
            val result = try {
                App.retrofitService.changePassword(
                    "Bearer $token",
                    ChangePasswordRequest(oldPassword, newPassword)
                )
                Result.success(Unit)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    data class GlobalProfilePayload(
        val profile: UserProfileDto,
        val totalDeals: Int,
        val dealsPerMonth: Double
    )

    fun globalProfile(token: String, done: (Result<GlobalProfilePayload>) -> Unit) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val prof = App.retrofitService.getProfile(bearer)
                rememberSessionToken(prof.role, prof.agentCode, token)
                val perf = runCatching { App.retrofitService.getPerformance(bearer) }.getOrNull()
                val deals = perf?.stats?.totalDealsMade
                    ?: perf?.sales?.count { it.status.equals("deal", ignoreCase = true) }
                    ?: 0
                val ratio = if (deals > 0) kotlin.math.round(deals / 2.0 * 10) / 10.0 else 0.0
                Result.success(
                    GlobalProfilePayload(
                        profile = prof,
                        totalDeals = deals,
                        dealsPerMonth = ratio
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    data class GlobalDealDetailsPayload(
        val projectId: Long,
        val clientName: String,
        val isReturningClient: Boolean,
        val clientPhone: String,
        val agentResponsible: String,
        val agentPhone: String,
        val productType: String,
        val dealType: String,
        val initialPrice: Double,
        val dealDetails: String,
        val activities: List<ProjectActivityDto> = emptyList(),
        val installmentCount: Int
    )

    fun globalProjectDetails(
        token: String,
        projectId: Long,
        fallbackClientName: String = "PT Arunika Web",
        fallbackProduct: String = "Web Program",
        fallbackPrice: Double = 0.0,
        fallbackAgent: String = "Tony Stark",
        done: (Result<GlobalDealDetailsPayload>) -> Unit
    ) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val detail = App.retrofitService.getProjectDetail(bearer, projectId)
                val items = runCatching { App.retrofitService.getItems(bearer) }.getOrDefault(emptyList())
                val itemMap = items.associateBy { it.id }

                val p = detail.project
                val firstItemId = detail.items.firstOrNull()?.itemId
                val matchedItem = firstItemId?.let { itemMap[it] }
                val prodName = matchedItem?.itemName ?: fallbackProduct
                val detailDesc = detail.activities.firstOrNull()?.activityDescription
                    ?: matchedItem?.description
                    ?: "Implementation and development of the agency project solution package based on the client proposal."

                val resolvedClient = resolveClientName(
                    rawClientName = p.clientName.ifBlank { fallbackClientName },
                    projectId = p.id,
                    projectCode = p.projectCode,
                    agentCode = p.agentCode
                )

                val allProjects = runCatching { App.retrofitService.getProjects(bearer) }.getOrDefault(emptyList())
                val sameClientCount = allProjects.count {
                    (p.clientId != null && it.clientId == p.clientId) ||
                            it.clientName.equals(p.clientName, ignoreCase = true)
                }

                val installmentsCount = runCatching {
                    val resp = App.retrofitService.getProjectInstallments(bearer, projectId)
                    if (resp.isSuccessful) resp.body()?.months ?: 0 else 0
                }.getOrDefault(0)

                Result.success(
                    GlobalDealDetailsPayload(
                        projectId = p.id,
                        clientName = resolvedClient,
                        isReturningClient = sameClientCount > 1,
                        clientPhone = p.clientPhone?.ifBlank { "08xxxxxxxx" } ?: "08xxxxxxxx",
                        agentResponsible = p.agentCode?.ifBlank { fallbackAgent } ?: fallbackAgent,
                        agentPhone = p.clientPhone ?: "08123456789",
                        productType = prodName,
                        dealType = if ((localStatusOverrides[p.id] ?: p.status) == "deal") "Direct Deal" else "Follow-Up",
                        initialPrice = localValueOverrides[p.id] ?: (if (p.dealValue > 0) p.dealValue else fallbackPrice),
                        dealDetails = detailDesc,
                        activities = detail.activities,
                        installmentCount = installmentsCount
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    // ==========================================
    // UPLINE HELPERS
    // ==========================================

    data class UplineResolvedActivityItem(
        val projectId: Long,
        val headline: String,
        val clientName: String,
        val description: String,
        val time: String?
    )

    data class UplineHomePayload(
        val dashboard: UplineDashboardResponse,
        val notifications: List<NotificationDto>,
        val resolvedActivities: List<UplineResolvedActivityItem> = emptyList()
    )

    fun uplineHome(token: String, done: (Result<UplineHomePayload>) -> Unit) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val dash = App.retrofitService.getUplineDashboard(bearer)
                val crm = runCatching { App.retrofitService.getUplineCrm(bearer) }.getOrNull()
                val allProjects = runCatching { App.retrofitService.getProjects(bearer) }.getOrDefault(emptyList())
                val perf = runCatching { App.retrofitService.getPerformance(bearer) }.getOrNull()
                val notifs = runCatching { App.retrofitService.getNotifications(bearer) }.getOrDefault(emptyList())
                App.appContext?.let { PushNotificationHelper.dispatchUnreadNotifications(it, "upline_${token.takeLast(8)}", notifs) }

                // Data downline hanya dari endpoint role-aware, tidak memakai token pengguna lain.

                // Remember any non-anonymized projects from Upline's own list
                allProjects.forEach { p ->
                    rememberProjectClient(p.id, p.projectCode, p.agentCode, p.clientName)
                }
                crm?.projects?.forEach { p ->
                    rememberProjectClient(p.id, p.projectCode, p.agentCode, p.clientName)
                }

                val historyMap = linkedMapOf<Long, UplineActiveDealDto>()
                fun addHistory(id: Long, status: String, name: String?, code: String?, agent: String?, value: Double) {
                    val effectiveStatus = localStatusOverrides[id] ?: status
                    if (effectiveStatus != "follow_up" && !historyMap.containsKey(id)) {
                        historyMap[id] = UplineActiveDealDto(
                            id = id,
                            clientName = resolveClientName(name, id, code, agent),
                            amount = localValueOverrides[id] ?: value,
                            status = effectiveStatus
                        )
                    }
                }
                crm?.projects?.forEach { addHistory(it.id, it.status, it.clientName, it.projectCode, it.agentCode, it.dealValue) }
                allProjects.forEach { addHistory(it.id, it.status, it.clientName, it.projectCode, it.agentCode, it.dealValue) }
                // Map Recent Downline Activities:
                // - Text next to checkmark (`✓`): "PT Integra Cipta Data accepted the offer"
                // - Name below: Name of the Client (resolved from Downline's projects)
                val downlineProjects = (crm?.projects?.filter {
                    it.agentCode != null && !it.agentCode.equals("My Project", ignoreCase = true)
                } ?: emptyList())

                val resolvedActs = dash.activities.mapIndexed { idx, act ->
                    val matchingProjects = downlineProjects.filter {
                        it.agentCode.equals(act.agentCode, ignoreCase = true)
                    }
                    val chosenProject = if (matchingProjects.isNotEmpty()) {
                        matchingProjects[idx % matchingProjects.size]
                    } else {
                        crm?.projects?.getOrNull(idx % (crm.projects.size.coerceAtLeast(1)))
                    }
                    val projId = chosenProject?.id ?: 0L
                    val cName = resolveClientName(
                        rawClientName = chosenProject?.clientName,
                        projectId = projId,
                        projectCode = chosenProject?.projectCode,
                        agentCode = act.agentCode
                    )
                    UplineResolvedActivityItem(
                        projectId = projId,
                        headline = "PT Integra Cipta Data accepted the offer",
                        clientName = cName,
                        description = act.description,
                        time = act.time
                    )
                }

                val effectiveCut = when {
                    dash.monthlyCut > 0 -> dash.monthlyCut
                    perf != null && perf.stats.totalIncome > 0 -> perf.stats.totalIncome
                    else -> 0.0
                }
                Result.success(
                    UplineHomePayload(
                        dashboard = dash.copy(
                            monthlyCut = effectiveCut,
                            activeDeals = dash.activeDeals,
                            historyDeals = historyMap.values.toList()
                        ),
                        notifications = notifs,
                        resolvedActivities = resolvedActs
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun uplineDownlines(token: String, done: (Result<TeamResponse>) -> Unit) {
        scope.launch {
            val result = try {
                val res = App.retrofitService.getUplineDownlines("Bearer $token")
                Result.success(res)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun uplineCrm(token: String, done: (Result<DownlineCrmPayload>) -> Unit) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val crm = App.retrofitService.getUplineCrm(bearer)
                val masterItems = runCatching { App.retrofitService.getItems(bearer) }.getOrDefault(emptyList())
                val defaultProd = masterItems.firstOrNull()?.itemName ?: "Nursery Program"

                for (tok in candidateTokens(token)) {
                    if (tok != token) {
                        runCatching {
                            App.retrofitService.getProjects("Bearer $tok").forEach { dp ->
                                rememberProjectClient(dp.id, dp.projectCode, dp.agentCode, dp.clientName)
                            }
                        }
                    }
                }

                val enriched = crm.projects.map { p ->
                    val effectiveStatus = localStatusOverrides[p.id] ?: p.status
                    val effectiveValue = localValueOverrides[p.id] ?: p.dealValue
                    val cName = resolveClientName(p.clientName, p.id, p.projectCode, p.agentCode)
                    CrmProjectItem(
                        project = ProjectDto(
                            id = p.id,
                            projectCode = p.projectCode,
                            clientName = cName,
                            agentCode = p.agentCode,
                            status = effectiveStatus,
                            stage = p.stage,
                            progressPercent = p.progressPercent,
                            progressMessage = p.progressMessage,
                            dealValue = effectiveValue,
                            cancelReason = p.cancelReason,
                            createdAt = p.createdAt,
                            updatedAt = p.updatedAt
                        ),
                        productName = defaultProd
                    )
                }

                val activeProjects = enriched.filter { it.project.status == "follow_up" }
                val dealProjects = enriched.filter { it.project.status == "deal" }
                val droppedProjects = enriched.filter {
                    it.project.status == "no_deal" || it.project.status == "cancelled"
                }

                // Total Potential Value strictly sums ONLY the active (follow_up) deals
                val activePotentialValue = activeProjects.sumOf { it.project.dealValue }

                Result.success(
                    DownlineCrmPayload(
                        totalPotentialValue = activePotentialValue,
                        numberOfClients = crm.summary.numberOfClients,
                        activeProjects = activeProjects,
                        dealProjects = dealProjects,
                        droppedProjects = droppedProjects,
                        masterItems = masterItems
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    // ==========================================
    // ADMIN HELPERS
    // ==========================================

    data class AdminHomePayload(
        val overview: AdminOverviewResponse,
        val notifications: List<NotificationDto>,
        val recentProjects: List<ProjectDto>
    )

    fun adminHome(token: String, done: (Result<AdminHomePayload>) -> Unit) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val overview = App.retrofitService.getAdminOverview(bearer)
                val notifs = runCatching { App.retrofitService.getNotifications(bearer) }.getOrDefault(emptyList())
                App.appContext?.let { PushNotificationHelper.dispatchUnreadNotifications(it, "admin_${token.takeLast(8)}", notifs) }
                val projects = runCatching { App.retrofitService.getProjects(bearer) }.getOrDefault(emptyList())
                projects.forEach { p ->
                    rememberProjectClient(p.id, p.projectCode, p.agentCode, p.clientName)
                }
                Result.success(AdminHomePayload(overview, notifs, projects.take(6)))
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminAgents(token: String, role: String?, done: (Result<List<UserProfileDto>>) -> Unit) {
        scope.launch {
            val result = try {
                val agents = mutableListOf<UserProfileDto>()
                do {
                    val page = App.retrofitService.getAdminAgents("Bearer $token", role, limit = 100, offset = agents.size)
                    agents.addAll(page)
                    if (page.size == 100 && agents.size > 100000) {
                        throw IOException("Too many agents to load all assignments.")
                    }
                } while (page.size == 100)
                Result.success(agents.toList())
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminAssignDownlines(token: String, uplineId: Long, downlineIds: List<Long>, done: (Result<Unit>) -> Unit) {
        scope.launch {
            val result = try {
                App.retrofitService.assignDownlines("Bearer $token", uplineId, AssignDownlinesRequest(downlineIds))
                Result.success(Unit)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminCreateAgent(
        token: String,
        name: String,
        email: String,
        password: String,
        phoneNumber: String,
        role: String,
        agentType: String,
        ratePercent: Double,
        uplineId: Long?,
        done: (Result<UserProfileDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(
                    App.retrofitService.createAgent(
                        "Bearer $token",
                        CreateAgentRequest(
                            name = name.trim(),
                            email = email.trim(),
                            password = password.ifBlank { "password123" },
                            phoneNumber = phoneNumber.trim().ifBlank { null },
                            role = role.lowercase(),
                            agentType = agentType.lowercase(),
                            ratePercent = ratePercent,
                            uplineId = uplineId
                        )
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminUpdateAgent(
        token: String,
        agentId: Long,
        name: String? = null,
        email: String? = null,
        phoneNumber: String? = null,
        ratePercent: Double? = null,
        agentType: String? = null,
        isActive: Boolean? = null,
        deactivationReason: String? = null,
        done: (Result<UserProfileDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(
                    App.retrofitService.updateAgent(
                        "Bearer $token",
                        agentId,
                        UpdateAgentRequest(
                            name = name?.trim(),
                            email = email?.trim(),
                            phoneNumber = phoneNumber?.trim()?.ifBlank { null },
                            ratePercent = ratePercent,
                            agentType = agentType,
                            isActive = isActive,
                            deactivationReason = deactivationReason?.trim()
                        )
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    data class AdminMasterItemPayload(
        val categories: List<MasterCategoryDto>,
        val items: List<MasterItemDto>
    )

    fun adminMasterItems(token: String, done: (Result<AdminMasterItemPayload>) -> Unit) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val cats = App.retrofitService.getCategories(bearer)
                val items = App.retrofitService.getItems(bearer)
                Result.success(AdminMasterItemPayload(cats, items))
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminCreateCategory(
        token: String,
        name: String,
        description: String,
        done: (Result<MasterCategoryDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(
                    App.retrofitService.createCategory(
                        "Bearer $token",
                        CreateCategoryRequest(
                            categoryName = name.trim(),
                            description = description.trim().ifBlank { null }
                        )
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminUpdateCategory(
        token: String,
        categoryId: Long,
        name: String,
        description: String,
        done: (Result<MasterCategoryDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(
                    App.retrofitService.updateCategory(
                        "Bearer $token",
                        categoryId,
                        UpdateCategoryRequest(
                            categoryName = name.trim(),
                            description = description.trim().ifBlank { null }
                        )
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminDeleteCategory(
        token: String,
        categoryId: Long,
        done: (Result<Boolean>) -> Unit
    ) {
        scope.launch {
            val result = try {
                App.retrofitService.deleteCategory("Bearer $token", categoryId)
                Result.success(true)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminCreateItem(
        token: String,
        categoryId: Long,
        itemCode: String,
        itemName: String,
        basePrice: Double,
        description: String,
        done: (Result<MasterItemDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(
                    App.retrofitService.createMasterItem(
                        "Bearer $token",
                        CreateMasterItemRequest(
                            categoryId = categoryId,
                            itemCode = itemCode.trim().uppercase(),
                            itemName = itemName.trim(),
                            basePrice = basePrice,
                            description = description.trim().ifBlank { null }
                        )
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminUpdateItem(
        token: String,
        itemId: Long,
        categoryId: Long,
        itemName: String,
        basePrice: Double,
        description: String,
        done: (Result<MasterItemDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(
                    App.retrofitService.updateMasterItem(
                        "Bearer $token",
                        itemId,
                        UpdateMasterItemRequest(
                            categoryId = categoryId,
                            itemName = itemName.trim(),
                            basePrice = basePrice,
                            description = description.trim().ifBlank { null }
                        )
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminDeleteItem(
        token: String,
        itemId: Long,
        done: (Result<Boolean>) -> Unit
    ) {
        scope.launch {
            val result = try {
                App.retrofitService.deleteMasterItem("Bearer $token", itemId)
                Result.success(true)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    data class AdminProjectsPayload(
        val projects: List<ProjectDto>,
        val approvals: List<ApprovalDto>
    )

    fun adminProjects(token: String, done: (Result<AdminProjectsPayload>) -> Unit) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val rawProjects = App.retrofitService.getProjects(bearer)
                val projects = rawProjects.map { p ->
                    rememberProjectClient(p.id, p.projectCode, p.agentCode, p.clientName)
                    val effectiveStatus = localStatusOverrides[p.id] ?: p.status
                    val effectiveVal = localValueOverrides[p.id] ?: p.dealValue
                    p.copy(status = effectiveStatus, dealValue = effectiveVal)
                }
                val approvals = runCatching { App.retrofitService.getAdminApprovals(bearer) }.getOrDefault(emptyList())
                Result.success(AdminProjectsPayload(projects, approvals))
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminReviewApproval(
        token: String,
        approvalId: Long,
        decision: String,
        reason: String? = null,
        done: (Result<Boolean>) -> Unit
    ) {
        scope.launch {
            val result = try {
                App.retrofitService.reviewApproval(
                    "Bearer $token",
                    approvalId,
                    ApprovalReviewRequest(decision = decision, reason = reason)
                )
                Result.success(true)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    data class AdminPaymentsPayload(
        val invoices: List<InvoiceDto>,
        val payments: List<PaymentDto>,
        val commissions: List<CommissionDto>,
        val projects: List<ProjectDto> = emptyList(),
        val invoicePaidAmounts: Map<Long, Double> = emptyMap(),
        val installmentPlans: Map<Long, InstallmentPlanDto> = emptyMap()
    )

    fun adminPayments(token: String, page: Int, done: (Result<AdminPaymentsPayload>) -> Unit) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val listedInvoices = App.retrofitService.getInvoices(bearer, INVOICE_PAGE_SIZE, invoicePageOffset(page))
                val details = listedInvoices.map { App.retrofitService.getInvoiceDetail(bearer, it.id) }
                val invoices = details.map { it.invoice }
                val payments = runCatching { App.retrofitService.getPayments(bearer) }.getOrDefault(emptyList())
                val commissions = runCatching { App.retrofitService.getCommissions(bearer) }.getOrDefault(emptyList())
                val projects = runCatching { App.retrofitService.getProjects(bearer) }.getOrDefault(emptyList())
                projects.forEach { p ->
                    rememberProjectClient(p.id, p.projectCode, p.agentCode, p.clientName)
                }
                Result.success(AdminPaymentsPayload(
                    invoices, payments, commissions, projects,
                    details.associate { it.invoice.id to it.paidAmount },
                    details.mapNotNull { detail -> detail.installmentPlan?.let { detail.invoice.id to it } }.toMap()
                ))
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminCreateInstallmentPlan(token: String, invoiceId: Long, months: Int, done: (Result<InstallmentPlanDto>) -> Unit) {
        scope.launch {
            val result = try {
                Result.success(App.retrofitService.createInstallmentPlan(
                    "Bearer $token", invoiceId, CreateInstallmentPlanRequest(months)
                ))
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminCreatePayment(
        token: String,
        invoiceId: Long,
        amountPaid: Double,
        paymentMethod: String = "Transfer Bank",
        done: (Result<PaymentDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(
                    App.retrofitService.createPayment(
                        "Bearer $token",
                        CreatePaymentRequest(
                            invoiceId = invoiceId,
                            amountPaid = amountPaid,
                            paymentMethod = paymentMethod
                        )
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminCreateInvoice(
        token: String,
        projectId: Long,
        totalAmount: Double,
        dueDate: String,
        invoiceType: String = "full",
        notes: String? = null,
        done: (Result<InvoiceDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(
                    App.retrofitService.createInvoice(
                        "Bearer $token",
                        CreateInvoiceRequest(
                            projectId = projectId,
                            totalAmount = totalAmount,
                            dueDate = dueDate,
                            invoiceType = invoiceType,
                            notes = notes
                        )
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    // Catat sisa invoice saja: menghindari duplikasi pembayaran pada invoice partial.
    fun adminMarkInvoiceFullyPaid(token: String, invoiceId: Long, done: (Result<Boolean>) -> Unit) {
        scope.launch {
            val result = try {
                val detail = App.retrofitService.getInvoiceDetail("Bearer $token", invoiceId)
                val remaining = kotlin.math.round((detail.invoice.totalAmount - detail.paidAmount) * 100) / 100
                if (remaining <= 0.0) throw IllegalStateException("Invoice is already paid")
                App.retrofitService.createPayment("Bearer $token",
                    CreatePaymentRequest(invoiceId = invoiceId, amountPaid = remaining))
                Result.success(true)
            } catch (error: Exception) { Result.failure(errorMessage(error)) }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminDeclinePayment(token: String, invoiceId: Long, reason: String, done: (Result<Unit>) -> Unit) {
        scope.launch {
            val result = try {
                App.retrofitService.declineInstallmentPayment("Bearer $token", invoiceId, DeclinePaymentRequest(reason))
                Result.success(Unit)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    // Mencatat sisa komisi saja, setelah Admin benar-benar melakukan transfer.
    fun adminPayRemainingCommission(
        token: String,
        commissionId: Long,
        referenceNumber: String,
        notes: String,
        filePart: MultipartBody.Part?,
        done: (Result<Boolean>) -> Unit
    ) {
        scope.launch {
            val result = try {
                var detail = App.retrofitService.getCommissionDetail("Bearer $token", commissionId)
                if (detail.commission.payoutStatus == "pending") {
                    try {
                        App.retrofitService.approveCommission("Bearer $token", commissionId)
                        detail = App.retrofitService.getCommissionDetail("Bearer $token", commissionId)
                    } catch (e: Exception) {
                        throw IllegalStateException(errorMessage(e).message)
                    }
                }
                if (detail.commission.payoutStatus != "approved" && detail.commission.payoutStatus != "paid")
                    throw IllegalStateException("Commission is not approved yet. All client invoices must be paid first.")
                val remaining = kotlin.math.round((detail.commission.totalCommissionAmount - detail.paidAmount) * 100) / 100
                if (remaining <= 0.0) throw IllegalStateException("Commission is already paid")

                val commIdBody = commissionId.toString().toRequestBody("text/plain".toMediaTypeOrNull())
                val amountBody = remaining.toString().toRequestBody("text/plain".toMediaTypeOrNull())
                val refBody = referenceNumber.ifBlank { "" }.toRequestBody("text/plain".toMediaTypeOrNull())
                val notesBody = notes.ifBlank { "" }.toRequestBody("text/plain".toMediaTypeOrNull())

                App.retrofitService.createCommissionPayoutMultipart(
                    token = "Bearer $token",
                    file = filePart,
                    commissionId = commIdBody,
                    amountPaid = amountBody,
                    referenceNumber = refBody,
                    notes = notesBody
                )
                Result.success(true)
            } catch (error: Exception) { Result.failure(errorMessage(error)) }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminApproveCommission(
        token: String,
        commissionId: Long,
        done: (Result<CommissionDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(App.retrofitService.approveCommission("Bearer $token", commissionId))
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminPayoutCommission(
        token: String,
        commissionId: Long,
        amountPaid: Double,
        done: (Result<Boolean>) -> Unit
    ) {
        scope.launch {
            val result = try {
                App.retrofitService.createCommissionPayout(
                    "Bearer $token",
                    CreatePayoutRequest(
                        commissionId = commissionId,
                        amountPaid = amountPaid
                    )
                )
                Result.success(true)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    private fun saveBytesToDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): SavedDownload {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Failed to create file in Downloads")
            try {
                val stream = resolver.openOutputStream(uri) ?: throw IOException("Failed to open file in Downloads")
                stream.use { out -> out.write(bytes) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                if (resolver.update(uri, values, null, null) != 1) throw IOException("Failed to publish file in Downloads")
            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            }
            return SavedDownload("Downloads/$fileName", uri)
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: File(context.filesDir, Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            file.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            return SavedDownload(file.absolutePath, uri)
        }
    }

    fun generateProposal(
        context: Context,
        token: String,
        projectId: Long,
        clientName: String,
        productName: String,
        price: Double,
        details: String,
        done: (Result<SavedDownload>) -> Unit
    ) {
        scope.launch {
            val result = try {
                val bearer = "Bearer $token"
                val proposal = App.retrofitService.createProposal(
                    bearer,
                    projectId,
                    CreateProposalRequest(
                        title = "Proposal $clientName",
                        items = listOf(
                            ProposalItemInput(
                                itemName = productName.ifBlank { "Project Package" },
                                description = details.ifBlank { null },
                                quantity = 1,
                                unitPrice = if (price > 0) price else 10000.0
                            )
                        )
                    )
                ).proposal

                if (proposal.id <= 0) throw IOException("The proposal was created without a valid ID")
                val body = App.retrofitService.downloadProposalPdf(bearer, proposal.id)
                val bytes = body.bytes()
                if (bytes.isEmpty()) throw IOException("The downloaded proposal PDF is empty")
                val safeNum = proposal.proposalNumber
                    .ifBlank { "PRP-$projectId" }
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                Result.success(
                    saveBytesToDownloads(
                        context.applicationContext,
                        "$safeNum.pdf",
                        "application/pdf",
                        bytes
                    )
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminBroadcast(
        token: String,
        title: String,
        message: String,
        roles: List<String>? = null,
        done: (Result<BroadcastResponse>) -> Unit
    ) {
        scope.launch {
            val result = try {
                val res = App.retrofitService.sendBroadcast(
                    "Bearer $token",
                    BroadcastRequest(title = title.trim(), message = message.trim(), roles = roles)
                )
                App.appContext?.let { ctx ->
                    PushNotificationHelper.showSystemNotification(
                        context = ctx,
                        notificationId = (System.currentTimeMillis() % 100000).toInt(),
                        title = "Broadcast: ${title.trim()}",
                        message = message.trim()
                    )
                }
                Result.success(res)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    private fun fetchPdf(done: (Result<ByteArray>) -> Unit, load: suspend () -> okhttp3.ResponseBody) {
        scope.launch {
            val result = try {
                val bytes = load().bytes()
                if (bytes.isEmpty()) throw IOException("The generated PDF is empty")
                Result.success(bytes)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminReportPdf(token: String, reportType: String, from: String?, to: String?, done: (Result<ByteArray>) -> Unit) =
        fetchPdf(done) { App.retrofitService.downloadReportFile("Bearer $token", reportType, "pdf", from, to) }

    fun adminInstallmentAgreementPdf(
        token: String, invoiceId: Long, installments: Int, firstDueDate: String, done: (Result<ByteArray>) -> Unit
    ) = fetchPdf(done) {
        App.retrofitService.downloadInstallmentAgreement("Bearer $token", invoiceId, installments, firstDueDate)
    }

    fun savePdf(context: Context, fileName: String, bytes: ByteArray, done: (Result<SavedDownload>) -> Unit) {
        scope.launch {
            val result = try {
                Result.success(withContext(Dispatchers.IO) {
                    saveBytesToDownloads(context.applicationContext, fileName, "application/pdf", bytes)
                })
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminExportReport(
        token: String,
        reportType: String,
        from: String? = null,
        to: String? = null,
        done: (Result<ReportResponseDto>) -> Unit
    ) {
        scope.launch {
            val result = try {
                Result.success(
                    App.retrofitService.getReportData("Bearer $token", reportType, "json", from, to)
                )
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }

    fun adminDownloadReportFile(
        context: Context,
        token: String,
        reportType: String,
        format: String,
        from: String? = null,
        to: String? = null,
        done: (Result<String>) -> Unit
    ) {
        scope.launch {
            val result = try {
                val fmt = if (format.equals("excel", ignoreCase = true) || format.equals("xlsx", ignoreCase = true)) {
                    "excel"
                } else {
                    "pdf"
                }
                val ext = if (fmt == "excel") "xlsx" else "pdf"
                val mime = if (fmt == "excel") {
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                } else {
                    "application/pdf"
                }
                val body = App.retrofitService.downloadReportFile("Bearer $token", reportType, fmt, from, to)
                val bytes = body.bytes()
                val fileName = "Integra_${reportType}_${System.currentTimeMillis().toString().takeLast(5)}.$ext"
                val savedFile = saveBytesToDownloads(context, fileName, mime, bytes)
                Result.success(savedFile.path)
            } catch (error: Exception) {
                Result.failure(errorMessage(error))
            }
            withContext(Dispatchers.Main) { done(result) }
        }
    }
}

class SessionStore(context: Context) {
    // Untuk demo capstone lokal. Gunakan encrypted storage pada aplikasi production.
    private val preferences = context.applicationContext
        .getSharedPreferences("integra_session", Context.MODE_PRIVATE)

    fun save(session: LoginSession) {
        val user = session.user
        ApiService.rememberSessionToken(user.role, user.agentCode, session.token)
        preferences.edit()
            .putString("token", session.token)
            .putInt("id", user.id)
            .putString("agentCode", user.agentCode)
            .putString("name", user.name)
            .putString("email", user.email)
            .putString("role", user.role)
            .apply()
    }

    fun restore(): LoginSession? {
        val token = preferences.getString("token", null) ?: return null
        val user = AgencyUser(
            id = preferences.getInt("id", -1),
            agentCode = preferences.getString("agentCode", "").orEmpty(),
            name = preferences.getString("name", "").orEmpty(),
            email = preferences.getString("email", "").orEmpty(),
            role = preferences.getString("role", "").orEmpty()
        )
        ApiService.rememberSessionToken(user.role, user.agentCode, token)
        return LoginSession(token, user)
    }

    fun clear() = preferences.edit().clear().apply()
}
