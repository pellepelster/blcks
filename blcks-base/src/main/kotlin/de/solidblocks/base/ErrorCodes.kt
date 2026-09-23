package de.solidblocks.base

/**
 * Every code an [ErrorMessage] can carry. They reach the client as the `code` of a validation error
 * and are what it branches on, so a name here is a wire contract: renaming one changes the api.
 * Adding a code is free; removing one needs the frontend checked first.
 */
enum class ErrorCodes {
    /** A required value was absent or blank. */
    REQUIRED,

    /** A field the request had to carry was not sent at all. */
    MISSING_FIELD,

    /** The request itself could not be read - malformed body, wrong type. */
    INVALID_REQUEST,

    /** The value is shorter than the minimum, or longer than the maximum. */
    MIN_LENGTH,
    MAX_LENGTH,

    /** The value is below the minimum, or above the maximum. */
    MIN,
    MAX,

    /** The value does not match the pattern the field accepts. */
    PATTERN,

    /** The value is not one this field takes. */
    INVALID_VALUE,
    INVALID_BOOLEAN,
    INVALID_CHOICE,

    /** The configuration carried an attribute the option set does not define. */
    UNKNOWN_KEY,

    /** A list carries the same entry twice where each has to be distinct. */
    DUPLICATE_VALUE,

    /** A name that has to be unique is already in use. */
    NAME_TAKEN,

    /** The name is kept for blcks itself, so no tenant can take it. */
    NAME_RESERVED,

    /** The tenant already holds as many of these as it may hold. */
    LIMIT_REACHED,

    /** Registration was refused because the account already exists. */
    USER_EXISTS,

    /** The registration carried no email, or one that is not an address. */
    MISSING_EMAIL,
    INVALID_EMAIL,

    /** The registration carried no password. */
    MISSING_PASSWORD,

    /** The password does not agree with the realm password policy. */
    INVALID_PASSWORD,

    /** The named type has no implementation behind it. */
    UNKNOWN_TYPE,

    /** The service type is known, but new services of it cannot be created. */
    SERVICE_TYPE_NOT_AVAILABLE,

    /** The domain is not a domain, is not known, or is already serving another service. */
    INVALID_DOMAIN,
    UNKNOWN_DOMAIN,
    DOMAIN_IN_USE,

    /** The domain is still pending: the tenant has not proven control of the name, so it cannot serve a service. */
    DOMAIN_NOT_VERIFIED,

    /** The named environment is not one of the tenant's. */
    UNKNOWN_ENVIRONMENT,

    /** The selected artifact is not this service's, is not an archive, or holds nothing runnable. */
    UNKNOWN_ARTIFACT,
    INVALID_ARTIFACT,
    UNRUNNABLE_ARTIFACT,

    /** The service cannot be changed this way while it is deployed. */
    SERVICE_DEPLOYED,

    /** Another service still links to this one, so it cannot be deleted. */
    SERVICE_LINKED,

    /** The link names a service that cannot be linked, or a variable group it does not offer. */
    INVALID_LINK,

    /**
     * The link is correct, but the target does not run in the environment, or runs at a different
     * provider. A link publishes the address of the target's server, which routes in one
     * environment at one provider only.
     */
    LINK_NOT_IN_ENVIRONMENT,
    LINK_PROVIDER_MISMATCH,

    /** The environment already runs exactly this version of the service. */
    ALREADY_DEPLOYED,

    /** The previous deployment is still being reconciled; deploying again has to wait for it. */
    DEPLOYMENT_BUSY,

    /** There is nothing deployed to take out, or the named deployment is not known. */
    NO_ACTIVE_DEPLOYMENT,
    UNKNOWN_DEPLOYMENT,

    /** The deployment is superseded or deleted, so there is nothing to undeploy or to take out. */
    DEPLOYMENT_NOT_ACTIVE,

    /** The deployment's undeploy was asked for and still runs: it takes no takeout, and no redeploy until it is deleted. */
    DEPLOYMENT_UNDEPLOYING,

    /** The machine of the last deployment is still being destroyed; the next deployment waits for it. */
    SERVER_DELETING,

    /** A takeout of the deployment is pending or running; it reads what an undeploy would remove. */
    TAKEOUT_PENDING,

    /** The service type has no takeout of its own. */
    TAKEOUT_NOT_SUPPORTED,

    /** The service type exports no ports, so there is no tunnel to it worth opening. */
    CONNECT_NOT_SUPPORTED,

    /**
     * The service is connectable, but its deployment is not reachable yet: no server, no address,
     * or no wireguard identity.
     */
    CONNECT_NOT_READY,

    /** The service type keeps no secrets of its own, so there is nothing to rotate. */
    SECRET_ROTATION_NOT_SUPPORTED,

    /** The service has never run in the named environment, so it holds no secrets there. */
    SERVICE_NOT_IN_ENVIRONMENT,

    /** The service runs in more than one environment, and the request did not say which one. */
    ENVIRONMENT_AMBIGUOUS,

    /** The value is chosen on create and cannot be changed afterwards. */
    IMMUTABLE,

    /** A service manager refused the value; used where the reason is the manager's own. */
    REJECTED,

    /** The caller has made too many of these requests and has to wait; the response says how long. */
    RATE_LIMITED,
}
