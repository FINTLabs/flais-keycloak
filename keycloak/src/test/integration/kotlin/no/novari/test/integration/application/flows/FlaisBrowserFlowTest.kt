package no.novari.test.integration.application.flows

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import no.novari.test.common.environment.kc.KcEnvironment
import no.novari.test.common.environment.kc.KcEnvironmentExtension
import no.novari.test.common.fixture.TestStrings.Clients
import no.novari.test.common.fixture.TestStrings.Idps
import no.novari.test.common.fixture.TestStrings.Orgs
import no.novari.test.common.utils.KcUrl
import no.novari.test.common.utils.ScimFlow.ScimUser
import no.novari.test.integration.utils.KcContextParser
import no.novari.test.integration.utils.KcFlow.continueFromIdpSelector
import no.novari.test.integration.utils.KcFlow.continueFromMockIdp
import no.novari.test.integration.utils.KcFlow.continueFromOrgRemember
import no.novari.test.integration.utils.KcFlow.continueFromOrgSelector
import no.novari.test.integration.utils.KcFlow.loginWithMicrosoftScimUser
import no.novari.test.integration.utils.KcFlow.openAuthUrl
import no.novari.test.integration.utils.KcHttpClient
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertNotNull
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@ExtendWith(KcEnvironmentExtension::class)
class FlaisBrowserFlowTest {
    private val clientId = Clients.FLAIS_KEYCLOAK_DEMO
    private val orgAlias = Orgs.TELEMARK
    private val idpAlias = Idps.ENTRA_TELEMARK

    @Test
    fun `flow returns code after login`(
        env: KcEnvironment,
        scimUsers: List<ScimUser>,
    ) {
        val user =
            scimUsers.single { user ->
                user.emails.orEmpty().any {
                    it.value.endsWith("@$orgAlias.no")
                }
            }

        loginWithMicrosoftScimUser(env, clientId, orgAlias, idpAlias, user).use { resp ->
            assertEquals(200, resp.code)

            assertNotNull(resp.request.url.queryParameter("code"))
        }
    }

    @Test
    fun `with SSO cookie, org and idp selector is skipped and returns code after login`(
        env: KcEnvironment,
        scimUsers: List<ScimUser>,
    ) {
        val client = KcHttpClient.create(followRedirects = true)
        val user =
            scimUsers.single { user ->
                user.emails.orEmpty().any {
                    it.value.endsWith("@$orgAlias.no")
                }
            }

        loginWithMicrosoftScimUser(
            env,
            clientId,
            orgAlias,
            idpAlias,
            user,
            httpClient = client,
        ).use { loginResponse ->
            assertEquals(200, loginResponse.code)

            openAuthUrl(env = env, clientId = clientId, httpClient = client).use { resp ->
                assertEquals(200, resp.code)

                assertNotNull(resp.request.url.queryParameter("code"))
            }
        }
    }

    @ParameterizedTest(name = "continue from expired page returns code for {0}")
    @ValueSource(strings = [Orgs.TELEMARK, Orgs.ROGALAND])
    fun `continue from expired page returns code`(
        orgAlias: String,
        env: KcEnvironment,
        scimUsers: List<ScimUser>,
    ) {
        val client = KcHttpClient.create(followRedirects = true)
        val authUrl = KcUrl.authUrl(env, clientId).first
        val expiredContext = openExpiredPage(authUrl, client, orgAlias)
        val user = scimUsers.single { it.emails.orEmpty().any { email -> email.value.endsWith("@$orgAlias.no") } }
        val resumed =
            openAuthUrl(httpUrl = expiredContext.url.loginAction!!, httpClient = client).use { response ->
                KcContextParser.parseKcContext(response.body.string())
            }

        val providerResponse =
            if (orgAlias == Orgs.TELEMARK) {
                continueFromIdpSelector(resumed.url.loginAction!!, Idps.entra(orgAlias), client)
            } else {
                continueFromOrgRemember(resumed.url.loginAction!!, httpClient = client)
            }

        val mockIdpUrl = providerResponse.use { response -> response.request.url }
        val claims = buildJsonObject { put("oid", user.externalId) }

        continueFromMockIdp(mockIdpUrl, user.userName, client, claims).use { response ->
            assertNotNull(response.request.url.queryParameter("code"))
        }
    }

    @ParameterizedTest(name = "restart from expired page returns code for {0}")
    @ValueSource(strings = [Orgs.TELEMARK, Orgs.ROGALAND])
    fun `restart from expired page returns code`(
        orgAlias: String,
        env: KcEnvironment,
        scimUsers: List<ScimUser>,
    ) {
        val client = KcHttpClient.create(followRedirects = true)
        val authUrl = KcUrl.authUrl(env, clientId).first
        val expiredContext = openExpiredPage(authUrl, client, orgAlias)
        val user = scimUsers.single { it.emails.orEmpty().any { email -> email.value.endsWith("@$orgAlias.no") } }
        loginWithMicrosoftScimUser(
            env,
            clientId,
            orgAlias,
            Idps.entra(orgAlias),
            user,
            hasIdpSelector = orgAlias == Orgs.TELEMARK,
            httpClient = client,
            httpUrl = requireNotNull(authUrl.resolve(requireNotNull(expiredContext.url.loginRestartFlowUrl))),
        ).use { response ->
            assertNotNull(response.request.url.queryParameter("code"))
        }
    }

    private fun openExpiredPage(
        authUrl: HttpUrl,
        client: OkHttpClient,
        orgAlias: String,
    ): KcContextParser.KcContext {
        val orgSelector =
            openAuthUrl(httpUrl = authUrl, httpClient = client).use { response ->
                KcContextParser.parseKcContext(response.body.string())
            }

        val staleAction = requireNotNull(orgSelector.url.loginAction)

        continueFromOrgSelector(staleAction, orgAlias, client, hasRememberOrg = false).close()

        val expiredContext =
            openAuthUrl(httpUrl = staleAction, httpClient = client).use { response ->
                KcContextParser.parseKcContext(response.body.string())
            }

        return expiredContext
    }
}
