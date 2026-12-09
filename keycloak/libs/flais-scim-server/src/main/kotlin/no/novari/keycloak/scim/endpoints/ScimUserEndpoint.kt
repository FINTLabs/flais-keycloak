package no.novari.keycloak.scim.endpoints

import com.fasterxml.jackson.databind.node.ObjectNode
import com.unboundid.scim2.common.annotations.Attribute
import com.unboundid.scim2.common.exceptions.BadRequestException
import com.unboundid.scim2.common.messages.ErrorResponse
import com.unboundid.scim2.common.messages.PatchRequest
import com.unboundid.scim2.common.messages.SortOrder
import com.unboundid.scim2.common.types.Email
import com.unboundid.scim2.common.types.EnterpriseUserExtension
import com.unboundid.scim2.common.types.Role
import com.unboundid.scim2.common.utils.ApiConstants
import com.unboundid.scim2.common.utils.JsonUtils
import com.unboundid.scim2.server.annotations.ResourceType
import com.unboundid.scim2.server.utils.SchemaChecker
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.DELETE
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.GET
import jakarta.ws.rs.InternalServerErrorException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.PATCH
import jakarta.ws.rs.POST
import jakarta.ws.rs.PUT
import jakarta.ws.rs.Path
import jakarta.ws.rs.PathParam
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.UriBuilder
import jakarta.ws.rs.core.UriInfo
import no.novari.keycloak.scim.config.ConfigurationError
import no.novari.keycloak.scim.context.ScimContext
import no.novari.keycloak.scim.resources.FintUserExtension
import no.novari.keycloak.scim.resources.SearchHandler
import no.novari.keycloak.scim.resources.UserResource
import no.novari.keycloak.scim.search.ScimCursor
import no.novari.keycloak.scim.search.ScimPage
import no.novari.keycloak.scim.search.ScimUserSearchCriteria
import no.novari.keycloak.scim.search.ScimUserSearchResult
import no.novari.keycloak.scim.search.jpa.JpaScimUserSearch
import no.novari.keycloak.scim.utils.EntraScimTransformer
import no.novari.keycloak.scim.utils.ResourcePath
import no.novari.keycloak.scim.utils.ResourceTypeDefinitionUtil.createResourceTypeDefinition
import no.novari.keycloak.scim.utils.ScimResourcePreparer
import no.novari.keycloak.scim.utils.ScimRoles
import no.novari.keycloak.scim.utils.UserPrincipalNameDomainMatcher
import org.jboss.logging.Logger
import org.keycloak.models.FederatedIdentityModel
import org.keycloak.models.RoleModel
import org.keycloak.models.UserModel
import org.keycloak.util.JsonSerialization

@ResourceType(
    description = "User Account",
    name = "User",
    schema = UserResource::class,
    optionalSchemaExtensions = [EnterpriseUserExtension::class, FintUserExtension::class],
)
@ResourcePath("Users")
class ScimUserEndpoint(
    private val scimContext: ScimContext,
) {
    private val logger: Logger = Logger.getLogger(ScimUserEndpoint::class.java)

    @GET
    @Produces(ApiConstants.MEDIA_TYPE_SCIM, MediaType.APPLICATION_JSON)
    fun getUsers(
        @Context uriInfo: UriInfo,
    ): Response {
        val parameters = uriInfo.queryParameters
        val cursorRequested = parameters.containsKey(ApiConstants.QUERY_PARAMETER_PAGE_CURSOR)
        val cursorState =
            when {
                !cursorRequested -> "absent"
                parameters.getFirst(ApiConstants.QUERY_PARAMETER_PAGE_CURSOR).isNullOrBlank() -> "initial"
                else -> "resume"
            }
        logger.debugf(
            "SCIM user search requested. org=%s pagination=%s cursor=%s filter=%s startIndex=%s count=%s sortBy=%s sortOrder=%s",
            scimContext.organization.alias,
            if (cursorRequested) "cursor" else "index",
            cursorState,
            parameters.getFirst(ApiConstants.QUERY_PARAMETER_FILTER),
            parameters.getFirst(ApiConstants.QUERY_PARAMETER_PAGE_START_INDEX),
            parameters.getFirst(ApiConstants.QUERY_PARAMETER_PAGE_SIZE),
            parameters.getFirst(ApiConstants.QUERY_PARAMETER_SORT_BY),
            parameters.getFirst(ApiConstants.QUERY_PARAMETER_SORT_ORDER),
        )
        val searchHandler = SearchHandler<UserResource>(RESOURCE_TYPE_DEFINITION, uriInfo)
        val scimRole =
            requireNotNull(scimContext.realm.getRole(ScimRoles.SCIM_MANAGED_ROLE)) {
                "SCIM managed role not found"
            }

        return nativeSearch(searchHandler, scimRole)
    }

    /**
     * Database-backed search. Produces an exact `totalResults` and fetches only the requested page,
     * instead of materializing every organization member.
     */
    private fun nativeSearch(
        searchHandler: SearchHandler<UserResource>,
        scimRole: RoleModel,
    ): Response {
        val groupId = scimContext.orgProvider.getOrganizationGroup(scimContext.organization).id
        val queryHash = ScimCursor.queryHash(searchHandler.filter, groupId)
        val page =
            try {
                resolvePage(searchHandler, queryHash)
            } catch (e: BadRequestException) {
                logger.debugf(
                    "SCIM pagination rejected. org=%s queryHash=%s reason=%s",
                    scimContext.organization.alias,
                    queryHash,
                    e.message,
                )
                throw e
            }
        val pagination = if (page is ScimPage.Keyset) "cursor" else "index"
        val criteria =
            ScimUserSearchCriteria(
                organizationGroupId = groupId,
                scimRoleId = scimRole.id,
                page = page,
                filter = searchHandler.filter,
                sortBy = searchHandler.sortBy,
                sortAscending = searchHandler.sortOrder != SortOrder.DESCENDING,
            )

        val userSearch = JpaScimUserSearch(scimContext.session, scimContext.realm)
        return when (val result = userSearch.search(criteria)) {
            is ScimUserSearchResult.Page -> {
                val nextCursor =
                    if (page is ScimPage.Keyset && result.hasMore && result.users.isNotEmpty()) {
                        ScimCursor(queryHash, result.users.last().id).encode()
                    } else {
                        null
                    }

                val searchResult =
                    searchHandler.createPagedSearchResult(
                        result.users.asSequence().map { translateUser(it) },
                        result.totalResults,
                        nextCursor,
                        cursorPagination = page is ScimPage.Keyset,
                    )
                logger.debugf(
                    "SCIM user search completed. org=%s pagination=%s queryHash=%s totalResults=%d returned=%d hasMore=%s nextCursor=%s",
                    scimContext.organization.alias,
                    pagination,
                    queryHash,
                    searchResult.totalResults,
                    searchResult.resources.size,
                    result.hasMore,
                    nextCursor != null,
                )
                Response.ok(searchResult).build()
            }

            is ScimUserSearchResult.Unsupported -> {
                logger.warnf(
                    "SCIM user search cannot be pushed to the database. org=%s pagination=%s queryHash=%s reason=%s",
                    scimContext.organization.alias,
                    pagination,
                    queryHash,
                    result.reason,
                )
                if (page is ScimPage.Keyset) {
                    throw BadRequestException.invalidValue(
                        "cursor pagination cannot be used for this query: ${result.reason}",
                    )
                }
                Response
                    .status(Response.Status.BAD_REQUEST)
                    .type(ApiConstants.MEDIA_TYPE_SCIM)
                    .entity(
                        ErrorResponse(400).apply {
                            detail = result.reason
                        },
                    ).build()
            }
        }
    }

    private fun resolvePage(
        searchHandler: SearchHandler<UserResource>,
        queryHash: String,
    ): ScimPage {
        if (!searchHandler.cursorRequested) {
            return ScimPage.Index(
                firstResult = (searchHandler.startIndex ?: 1).coerceAtLeast(1) - 1,
                maxResults = searchHandler.count,
            )
        }

        if (searchHandler.startIndex != null) {
            throw BadRequestException.invalidValue("cursor cannot be combined with startIndex")
        }
        if (searchHandler.sortBy != null) {
            throw BadRequestException.invalidValue("cursor cannot be combined with sortBy")
        }

        val after =
            searchHandler.cursor
                ?.takeIf { it.isNotBlank() }
                ?.let { cursor ->
                    ScimCursor.decode(cursor, queryHash)?.lastId
                        ?: throw BadRequestException.invalidValue("cursor is malformed or does not match this query")
                }

        return ScimPage.Keyset(after, searchHandler.count)
    }

    @GET
    @Path("/{id}")
    @Produces(ApiConstants.MEDIA_TYPE_SCIM, MediaType.APPLICATION_JSON)
    fun getUser(
        @PathParam("id") id: String,
    ): Response {
        val user =
            scimContext.orgProvider
                .getMemberById(scimContext.organization, id)
                ?: run {
                    logger.debugf("SCIM user lookup returned no result. org=%s userId=%s", scimContext.organization.alias, id)
                    return Response
                        .status(Response.Status.NOT_FOUND)
                        .type(ApiConstants.MEDIA_TYPE_SCIM)
                        .entity(
                            ErrorResponse(404).apply {
                                detail = "No user found with id $id"
                            },
                        ).build()
                }

        assertUserScimManaged(user)

        val scimUser =
            translateUser(user).let {
                val resourcePreparer =
                    ScimResourcePreparer<UserResource>(
                        RESOURCE_TYPE_DEFINITION,
                        scimContext.session.context.uri,
                    )
                resourcePreparer.setResourceTypeAndLocation(it)
                resourcePreparer.trimRetrievedResource(it)
            }
        return Response.ok(scimUser).build()
    }

    @POST
    @Produces(ApiConstants.MEDIA_TYPE_SCIM, MediaType.APPLICATION_JSON)
    @Consumes(ApiConstants.MEDIA_TYPE_SCIM, MediaType.APPLICATION_JSON)
    fun createUser(scimUser: UserResource): Response {
        val resourcePreparer =
            ScimResourcePreparer<UserResource>(
                RESOURCE_TYPE_DEFINITION,
                scimContext.session.context.uri,
            )
        val node = SCHEMA_CHECKER.removeReadOnlyAttributes(scimUser.asGenericScimResource().objectNode)
        val normalizedNode = EntraScimTransformer.normalizeExtensionSchemas(node, RESOURCE_TYPE_DEFINITION)

        SCHEMA_CHECKER.checkCreate(normalizedNode).throwSchemaExceptions()

        val userProvider = scimContext.session.users()
        if (userProvider.getUserById(scimContext.realm, scimUser.userName) != null) {
            logger.warnf("SCIM user create conflict. org=%s", scimContext.organization.alias)
            return Response
                .status(Response.Status.CONFLICT)
                .type(ApiConstants.MEDIA_TYPE_SCIM)
                .entity(
                    ErrorResponse(409).apply {
                        scimType = "uniqueness"
                        detail = "A user with userName ${scimUser.userName} already exists"
                    },
                ).build()
        }

        logger.debugf("Creating SCIM user. org=%s", scimContext.organization.alias)
        val user = userProvider.addUser(scimContext.realm, scimUser.userName)
        val scimRole =
            requireNotNull(scimContext.realm.getRole(ScimRoles.SCIM_MANAGED_ROLE)) {
                "SCIM managed role not found"
            }
        user.grantRole(scimRole)
        updateUserModel(user, scimUser)

        scimContext.orgProvider.addManagedMember(scimContext.organization, user)
        updateUserIdpLinking(user)

        logger.infof("SCIM user created. org=%s userId=%s", scimContext.organization.alias, user.id)

        val result =
            translateUser(user).let {
                resourcePreparer.trimCreatedResource(it, scimUser)
            }
        val resultURI = UriBuilder.fromUri(scimContext.session.context.uri.absolutePath).path(result.id).build()
        return Response.created(resultURI).entity(result).build()
    }

    @PUT
    @Path("/{id}")
    @Produces(ApiConstants.MEDIA_TYPE_SCIM, MediaType.APPLICATION_JSON)
    @Consumes(ApiConstants.MEDIA_TYPE_SCIM, MediaType.APPLICATION_JSON)
    fun updateUser(
        @PathParam("id") id: String,
        updatedScimUser: UserResource,
    ): Response {
        val user =
            runCatching { scimContext.orgProvider.getMemberById(scimContext.organization, id) }.getOrElse {
                throw NotFoundException("No user found with id $id")
            }
        assertUserScimManaged(user)
        assertUserOrganizationManaged(user)

        val node = updatedScimUser.asGenericScimResource().objectNode
        val normalizedNode = EntraScimTransformer.normalizeExtensionSchemas(node, RESOURCE_TYPE_DEFINITION)

        JsonUtils.valueToNode<ObjectNode>(translateUser(user)).apply {
            SCHEMA_CHECKER
                .checkReplace(normalizedNode, SCHEMA_CHECKER.removeReadOnlyAttributes(this))
                .throwSchemaExceptions()
        }

        updateUserModel(user, updatedScimUser)
        updateUserIdpLinking(user)
        logger.infof("SCIM user replaced. org=%s userId=%s", scimContext.organization.alias, user.id)

        val result =
            translateUser(user).let {
                val resourcePreparer =
                    ScimResourcePreparer<UserResource>(
                        RESOURCE_TYPE_DEFINITION,
                        scimContext.session.context.uri,
                    )
                resourcePreparer.trimReplacedResource(it, updatedScimUser)
            }

        return Response.ok(result).build()
    }

    @PATCH
    @Path("/{id}")
    @Produces(ApiConstants.MEDIA_TYPE_SCIM, MediaType.APPLICATION_JSON)
    @Consumes(ApiConstants.MEDIA_TYPE_SCIM, MediaType.APPLICATION_JSON)
    fun patchUser(
        @PathParam("id") id: String,
        patchOperations: PatchRequest,
    ): Response {
        val user =
            runCatching { scimContext.orgProvider.getMemberById(scimContext.organization, id) }.getOrElse {
                throw NotFoundException("No user found with id $id")
            }
        assertUserScimManaged(user)
        assertUserOrganizationManaged(user)

        val normalizedPatch = EntraScimTransformer.normalizePatch(patchOperations, RESOURCE_TYPE_DEFINITION)

        val node =
            JsonUtils.valueToNode<ObjectNode>(translateUser(user)).apply {
                SCHEMA_CHECKER
                    .checkModify(normalizedPatch, SCHEMA_CHECKER.removeReadOnlyAttributes(this))
                    .throwSchemaExceptions()
                normalizedPatch.forEach { it.apply(this) }
            }

        val scimUser =
            runCatching {
                JsonUtils.getObjectReader().treeToValue(node, UserResource::class.java)
            }.getOrElse {
                throw InternalServerErrorException(it.message, it)
            }

        updateUserModel(user, scimUser)
        updateUserIdpLinking(user)
        logger.infof("SCIM user patched. org=%s userId=%s", scimContext.organization.alias, user.id)

        val result =
            translateUser(user).let {
                val resourcePreparer =
                    ScimResourcePreparer<UserResource>(
                        RESOURCE_TYPE_DEFINITION,
                        scimContext.session.context.uri,
                    )
                resourcePreparer.trimModifiedResource(it, patchOperations)
            }

        return Response.ok(result).build()
    }

    @DELETE
    @Path("/{id}")
    fun deleteUser(
        @PathParam("id") id: String,
    ): Response {
        val user =
            scimContext.orgProvider.getMemberById(
                scimContext.organization,
                id,
            ) ?: throw NotFoundException("No user found with id $id")

        assertUserScimManaged(user)

        if (!scimContext.orgProvider.isManagedMember(scimContext.organization, user)) {
            logger.warnf(
                "SCIM delete rejected because user is not an organization managed member. org=%s userId=%s",
                scimContext.organization.alias,
                user.id,
            )
            throw NotFoundException("User is not part of the organization")
        }

        scimContext.orgProvider.removeMember(scimContext.organization, user)
        logger.infof("SCIM user removed from organization. org=%s userId=%s", scimContext.organization.alias, user.id)
        return Response.noContent().build()
    }

    private fun translateUser(user: UserModel) =
        UserResource().apply {
            id = user.id
            externalId = user.getExternalId()
            userName = user.username
            active = user.isEnabled
            emails =
                user.email
                    ?.takeIf { it.isNotBlank() }
                    ?.let { address ->
                        mutableListOf(
                            Email().apply {
                                primary = true
                                type = "work" // We only support work
                                value = address
                            },
                        )
                    }
            roles =
                user
                    .getAttributeStream("rawRoles")
                    .map { JsonSerialization.readValue(it, Role::class.java) }
                    .toList()
                    .toMutableList()

            setExtension(
                FintUserExtension().apply {
                    employeeId = user.getFirstAttribute("employeeId")
                    studentNumber = user.getFirstAttribute("studentNumber")
                    userPrincipalName = user.getFirstAttribute("userPrincipalName")
                    givenName = user.firstName
                    familyName = user.lastName
                },
            )
        }

    private fun updateUserModel(
        user: UserModel,
        scimUser: UserResource,
    ) {
        user.username = scimUser.userName
        user.isEnabled = scimUser.active!!

        user.setExternalId(scimUser.externalId)

        scimUser.emails?.find { it.primary ?: false }?.let { email ->
            user.email = email.value
            user.isEmailVerified = true
        } ?: run {
            user.email = null
            user.isEmailVerified = false
        }

        scimUser.roles?.let {
            user.removeAttribute("rawRoles")
            user.setAttribute("rawRoles", it.map(JsonSerialization::writeValueAsString))

            user.removeAttribute("roles")
            user.setAttribute(
                "roles",
                it.map { role -> role.value },
            )
        } ?: run {
            user.removeAttribute("rawRoles")
            user.removeAttribute("roles")
        }

        val fintUserExtClass = FintUserExtension::class.java
        val extension = scimUser.getExtension(fintUserExtClass)

        val excludedFields = setOf("givenName", "familyName")

        val attributeFields =
            fintUserExtClass.declaredFields
                .filter { it.isAnnotationPresent(Attribute::class.java) }
                .filter { it.name !in excludedFields }

        if (extension == null) {
            user.firstName = null
            user.lastName = null

            attributeFields.forEach { field ->
                user.removeAttribute(field.name)
            }

            return
        }

        user.firstName = extension.givenName
        user.lastName = extension.familyName

        attributeFields.forEach { field ->
            field.isAccessible = true
            val value = field.get(extension)

            if (value != null) {
                user.setSingleAttribute(field.name, value.toString())
            } else {
                user.removeAttribute(field.name)
            }
        }
    }

    private fun updateUserIdpLinking(user: UserModel) {
        if (!scimContext.config.linkIdp) return

        val userPrincipalNameMatcher =
            UserPrincipalNameDomainMatcher.from(user.getFirstAttribute("userPrincipalName"))
                ?: return
        val externalId = user.getExternalId() ?: return

        val userProvider = scimContext.session.users()

        val organizationIdps =
            scimContext.orgProvider
                .getIdentityProviders(scimContext.organization)
                .toList()
        val organizationIdpAliases = organizationIdps.map { it.alias }.toSet()
        val anyDomainIdpAliases = scimContext.config.linkIdpAny
        val domains =
            scimContext.organization.domains
                .toList()
                .filter { !it.identityProviderAlias.isNullOrBlank() }

        if (!organizationIdpAliases.containsAll(anyDomainIdpAliases)) {
            throw ConfigurationError("SCIM_LINK_IDP_ANY contains an IDP not linked to this organization")
        }
        if (domains.any { it.identityProviderAlias !in organizationIdpAliases }) {
            throw ConfigurationError("An organization domain references an IDP not linked to this organization")
        }
        if (anyDomainIdpAliases.isEmpty() && domains.isEmpty()) {
            return
        }

        val matchingIdpAliases =
            anyDomainIdpAliases +
                domains
                    .filter { userPrincipalNameMatcher.matches(it.name) }
                    .map { it.identityProviderAlias }

        logger.debugf(
            "Resolved federated identity links. org=%s userId=%s providerCount=%d",
            scimContext.organization.alias,
            user.id,
            matchingIdpAliases.size,
        )

        matchingIdpAliases.forEach { provider ->
            if (userProvider.getFederatedIdentity(scimContext.realm, user, provider) != null) return@forEach
            val federatedIdentity =
                FederatedIdentityModel(
                    provider,
                    externalId,
                    user.username,
                )
            userProvider.addFederatedIdentity(scimContext.realm, user, federatedIdentity)
            logger.infof(
                "Federated identity linked. org=%s userId=%s provider=%s",
                scimContext.organization.alias,
                user.id,
                provider,
            )
        }

        scimContext.session
            .users()
            .getFederatedIdentitiesStream(scimContext.realm, user)
            .filter { it.identityProvider in organizationIdpAliases && it.identityProvider !in matchingIdpAliases }
            .forEach {
                scimContext.session.users().removeFederatedIdentity(scimContext.realm, user, it.identityProvider)
                logger.infof(
                    "Federated identity unlinked. org=%s userId=%s provider=%s",
                    scimContext.organization.alias,
                    user.id,
                    it.identityProvider,
                )
            }
    }

    private fun assertUserScimManaged(user: UserModel) {
        val scimRole =
            requireNotNull(scimContext.realm.getRole(ScimRoles.SCIM_MANAGED_ROLE)) {
                "SCIM managed role not found"
            }
        if (!user.hasRole(scimRole)) {
            logger.warnf(
                "SCIM managed role check failed. org=%s userId=%s",
                scimContext.organization.alias,
                user.id,
            )
            throw ForbiddenException("User is not SCIM-Managed ${user.id}")
        }
    }

    private fun assertUserOrganizationManaged(user: UserModel) {
        if (!scimContext.orgProvider.isManagedMember(scimContext.organization, user)) {
            logger.warnf(
                "SCIM organization membership check failed. org=%s userId=%s",
                scimContext.organization.alias,
                user.id,
            )
            throw ForbiddenException("User is not part of the organization")
        }
    }

    fun UserModel.getExternalId(): String? = this.getFirstAttribute("externalId")

    fun UserModel.setExternalId(id: String) {
        this.setSingleAttribute("externalId", id)
    }

    companion object {
        val RESOURCE_TYPE_DEFINITION = createResourceTypeDefinition<ScimUserEndpoint>()
        private val SCHEMA_CHECKER = SchemaChecker(RESOURCE_TYPE_DEFINITION)
    }
}
