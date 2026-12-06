package com.neuq.tt.data.repository

import com.neuq.tt.core.network.AuthManager
import com.neuq.tt.domain.model.LoginFailureKind
import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.model.SessionState
import com.neuq.tt.domain.repository.AuthRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 把同步网络门面切到 IO；首次认证前的旧凭据清理也在这里先于 CAS 请求执行。 */
class AuthRepositoryImpl(
    private val manager: AuthManager,
    private val firstAuthCleanup: FirstAuthCleanup,
) : AuthRepository {

    override suspend fun login(studentId: String, password: String): LoginOutcome =
        withContext(Dispatchers.IO) {
            if (firstAuthCleanup.prepareIfNeeded() == FirstAuthCleanupResult.FAILED) {
                /* 清理没有可靠完成时不得继续：否则旧 Cookie 可能被 CAS 当作已有会话直接放行。 */
                return@withContext LoginOutcome.Failure(LoginFailureKind.STORAGE)
            }
            manager.login(studentId, password)
        }

    override suspend fun probe(): SessionState =
        withContext(Dispatchers.IO) { manager.probe() }

    override fun currentSession(): SessionState = manager.currentSession()
}
