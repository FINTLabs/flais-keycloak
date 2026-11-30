package no.novari.authenticator.broker

import jakarta.ws.rs.core.Response
import no.novari.utils.BrokerLoginFailureReasons
import org.keycloak.authentication.AuthenticationFlowContext
import org.keycloak.authentication.AuthenticationFlowError
import org.keycloak.authentication.AuthenticationFlowException
import org.keycloak.authentication.authenticators.broker.IdpDetectExistingBrokerUserAuthenticator
import org.keycloak.authentication.authenticators.broker.util.SerializedBrokeredIdentityContext
import org.keycloak.broker.provider.BrokeredIdentityContext
import org.keycloak.events.Details
import org.keycloak.events.Errors
import org.keycloak.models.AuthenticatorConfigModel

class DetectExistingUserAuthenticator : IdpDetectExistingBrokerUserAuthenticator() {
    override fun authenticateImpl(
        context: AuthenticationFlowContext,
        serializedCtx: SerializedBrokeredIdentityContext,
        brokerContext: BrokeredIdentityContext,
    ) {
        val authSession = context.authenticationSession

        authSession.removeAuthNote(EXISTING_USER_INFO)

        val username = getUsername(context, serializedCtx, brokerContext)

        val errorMessageKey =
            context.authenticatorConfig.requiredValue(
                DetectExistingUserAuthenticatorConfig.ERROR_MESSAGE_KEY,
                DetectExistingUserAuthenticatorConfig.MISSING_ERROR_MESSAGE_KEY_MESSAGE,
            )

        val requiredRoleName =
            context.authenticatorConfig.requiredValue(
                DetectExistingUserAuthenticatorConfig.REQUIRED_ROLE,
                DetectExistingUserAuthenticatorConfig.MISSING_REQUIRED_ROLE_MESSAGE,
            )

        if (username.isNullOrBlank()) {
            reject(context, errorMessageKey, BrokerLoginFailureReasons.MISSING_USERNAME)
            return
        }

        val existingUser =
            checkExistingUser(
                context,
                username,
                serializedCtx,
                brokerContext,
            )

        if (existingUser == null) {
            reject(context, errorMessageKey, Errors.USER_NOT_FOUND)
            return
        }

        val requiredRole = context.realm.getRole(requiredRoleName)
        val user = context.session.users().getUserById(context.realm, existingUser.existingUserId)

        if (requiredRole == null) {
            reject(context, errorMessageKey, BrokerLoginFailureReasons.REQUIRED_ROLE_NOT_FOUND)
            return
        }

        if (user == null) {
            reject(context, errorMessageKey, Errors.USER_NOT_FOUND)
            return
        }

        if (!user.isEnabled) {
            reject(context, errorMessageKey, Errors.USER_DISABLED)
            return
        }

        if (!user.hasRole(requiredRole)) {
            reject(context, errorMessageKey, BrokerLoginFailureReasons.REQUIRED_ROLE_MISSING)
            return
        }

        authSession.setAuthNote(
            EXISTING_USER_INFO,
            existingUser.serialize(),
        )

        context.success()
    }

    override fun actionImpl(
        context: AuthenticationFlowContext,
        serializedCtx: SerializedBrokeredIdentityContext,
        brokerContext: BrokeredIdentityContext,
    ) {
        authenticateImpl(context, serializedCtx, brokerContext)
    }

    private fun AuthenticatorConfigModel?.requiredValue(
        key: String,
        missingValueMessage: String,
    ): String =
        this
            ?.config
            ?.get(key)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw AuthenticationFlowException(
                missingValueMessage,
                AuthenticationFlowError.INTERNAL_ERROR,
            )

    private fun reject(
        context: AuthenticationFlowContext,
        errorMessageKey: String,
        reason: String,
    ) {
        context.event
            .detail(Details.REASON, reason)
            .error(Errors.ACCESS_DENIED)

        val response =
            context
                .form()
                .setError(errorMessageKey)
                .createErrorPage(Response.Status.FORBIDDEN)

        context.failure(AuthenticationFlowError.INVALID_USER, response)
    }
}
