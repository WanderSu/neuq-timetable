package com.neuq.tt.data.repository

import com.neuq.tt.core.network.AuthManager
import com.neuq.tt.domain.model.LoginOutcome
import com.neuq.tt.domain.model.SessionState
import com.neuq.tt.domain.repository.AuthRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 把同步网络门面切到 IO；本层不追加登录语义。 */
class AuthRepositoryImpl(
    private val manager: AuthManager,
) : AuthRepository {

    override suspend fun login(studentId: String, password: String): LoginOutcome =
        withContext(Dispatchers.IO) { manager.login(studentId, password) }

    override suspend fun probe(): SessionState =
        withContext(Dispatchers.IO) { manager.probe() }

    override fun currentSession(): SessionState = manager.currentSession()
}
