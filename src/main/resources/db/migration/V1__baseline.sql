-- Public baseline. Schema only, plus the gateway scope catalog.
-- Product tenants, apps, and roles are not seeded. See examples/seed-demo.sql.

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: pgcrypto; Type: EXTENSION; Schema: -; Owner: -
--

CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA public;


--
-- Name: EXTENSION pgcrypto; Type: COMMENT; Schema: -; Owner: -
--

COMMENT ON EXTENSION pgcrypto IS 'cryptographic functions';


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: admin_audit_logs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.admin_audit_logs (
    id bigint NOT NULL,
    username character varying(256),
    user_id uuid,
    target_table character varying(64) NOT NULL,
    target_table_id character varying(64),
    action character varying(16) NOT NULL,
    ip character varying(64),
    before_snapshot jsonb,
    after_snapshot jsonb,
    diff jsonb,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT chk_admin_audit_logs_action CHECK (((action)::text = ANY ((ARRAY['create'::character varying, 'update'::character varying, 'delete'::character varying])::text[])))
);


--
-- Name: TABLE admin_audit_logs; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.admin_audit_logs IS 'Admin CUD audit: who changed which row, with before/after/diff';


--
-- Name: COLUMN admin_audit_logs.username; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.admin_audit_logs.username IS 'Actor login name / email / display name at write time';


--
-- Name: COLUMN admin_audit_logs.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.admin_audit_logs.user_id IS 'FK to users.id; actor';


--
-- Name: COLUMN admin_audit_logs.target_table; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.admin_audit_logs.target_table IS 'Table being changed, e.g. user_roles, role_permissions';


--
-- Name: COLUMN admin_audit_logs.target_table_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.admin_audit_logs.target_table_id IS 'Target table primary key (UUID text, or parent id for join tables)';


--
-- Name: COLUMN admin_audit_logs.action; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.admin_audit_logs.action IS 'create | update | delete';


--
-- Name: COLUMN admin_audit_logs.ip; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.admin_audit_logs.ip IS 'Client IP';


--
-- Name: COLUMN admin_audit_logs.before_snapshot; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.admin_audit_logs.before_snapshot IS 'Row/payload before change; NULL on create';


--
-- Name: COLUMN admin_audit_logs.after_snapshot; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.admin_audit_logs.after_snapshot IS 'Row/payload after change; NULL on delete';


--
-- Name: COLUMN admin_audit_logs.diff; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.admin_audit_logs.diff IS 'Changed fields: { field: { before, after } }';


--
-- Name: COLUMN admin_audit_logs.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.admin_audit_logs.created_at IS 'Event time';


--
-- Name: admin_audit_logs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.admin_audit_logs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: admin_audit_logs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.admin_audit_logs_id_seq OWNED BY public.admin_audit_logs.id;


--
-- Name: agent_api_keys; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.agent_api_keys (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    tenant_id uuid NOT NULL,
    user_id uuid,
    name character varying(128) NOT NULL,
    key_prefix character varying(24) NOT NULL,
    key_hash character varying(128) NOT NULL,
    audience character varying(32) NOT NULL,
    scopes text NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    expires_at timestamp with time zone,
    last_used_at timestamp with time zone,
    created_by uuid,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    revoked_at timestamp with time zone,
    agent_id uuid,
    CONSTRAINT chk_agent_api_keys_audience CHECK (((audience)::text = ANY ((ARRAY['ai'::character varying, 'mcp'::character varying])::text[])))
);


--
-- Name: TABLE agent_api_keys; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.agent_api_keys IS 'Tenant-scoped agent API keys (sk_live_...); hash only';


--
-- Name: COLUMN agent_api_keys.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.agent_api_keys.user_id IS 'Optional acting user for external-id mapping; NULL = tenant-level workload';


--
-- Name: COLUMN agent_api_keys.key_prefix; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.agent_api_keys.key_prefix IS 'First 16 chars of plaintext for admin list; not sufficient to authenticate';


--
-- Name: COLUMN agent_api_keys.audience; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.agent_api_keys.audience IS 'ai = AI Gateway; mcp = MCP Gateway; one key one audience';


--
-- Name: COLUMN agent_api_keys.scopes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.agent_api_keys.scopes IS 'Space-separated granted agent scopes';


--
-- Name: COLUMN agent_api_keys.agent_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.agent_api_keys.agent_id IS 'Optional first-class Agent owning this credential';


--
-- Name: agents; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.agents (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    tenant_id uuid NOT NULL,
    code character varying(64) NOT NULL,
    name character varying(128) NOT NULL,
    description character varying(512),
    owner_user_id uuid,
    delegation_mode character varying(32) DEFAULT 'ON_BEHALF_OF'::character varying NOT NULL,
    acting_user_id uuid,
    allowed_audiences character varying(128) DEFAULT 'ai,mcp'::character varying NOT NULL,
    max_scopes text,
    status character varying(32) DEFAULT 'ACTIVE'::character varying NOT NULL,
    created_by uuid,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT chk_agents_delegation_mode CHECK (((delegation_mode)::text = ANY ((ARRAY['AUTONOMOUS'::character varying, 'ON_BEHALF_OF'::character varying])::text[]))),
    CONSTRAINT chk_agents_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'DISABLED'::character varying])::text[])))
);


--
-- Name: TABLE agents; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.agents IS 'First-class AI Agent / Workload identity scoped to a tenant';


--
-- Name: COLUMN agents.owner_user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.agents.owner_user_id IS 'Human owner responsible for this agent';


--
-- Name: COLUMN agents.delegation_mode; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.agents.delegation_mode IS 'ON_BEHALF_OF (carries acting_user_id/act) or AUTONOMOUS';


--
-- Name: COLUMN agents.acting_user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.agents.acting_user_id IS 'Default acting user id for ON_BEHALF_OF external-id mapping';


--
-- Name: COLUMN agents.allowed_audiences; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.agents.allowed_audiences IS 'Comma-separated allowed gateway audiences (ai,mcp)';


--
-- Name: COLUMN agents.max_scopes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.agents.max_scopes IS 'Optional space-separated upper bound of scopes allowed for keys under this agent';


--
-- Name: apps; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.apps (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    tenant_id uuid NOT NULL,
    code character varying(128) NOT NULL,
    name character varying(256) NOT NULL,
    permission_prefix character varying(128),
    description character varying(512),
    icon_url character varying(1024),
    sort_order integer DEFAULT 0 NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE apps; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.apps IS 'Tenant-scoped business applications (Portal products), e.g. desk, notes';


--
-- Name: COLUMN apps.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.id IS 'Primary key (UUID)';


--
-- Name: COLUMN apps.tenant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.tenant_id IS 'FK to tenants.id; app belongs to this tenant';


--
-- Name: COLUMN apps.code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.code IS 'Stable app code within tenant; used for switch-context';


--
-- Name: COLUMN apps.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.name IS 'App display name shown in Portal';


--
-- Name: COLUMN apps.permission_prefix; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.permission_prefix IS 'Legacy prefix hint; app access is via user_app_assignments';


--
-- Name: COLUMN apps.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.description IS 'Optional description';


--
-- Name: COLUMN apps.icon_url; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.icon_url IS 'Optional icon URL for Portal tile';


--
-- Name: COLUMN apps.sort_order; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.sort_order IS 'Display order in Portal app list';


--
-- Name: COLUMN apps.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.enabled IS 'Whether app is visible and usable for switch-context';


--
-- Name: COLUMN apps.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.created_at IS 'Record creation time';


--
-- Name: COLUMN apps.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.apps.updated_at IS 'Last update time';


--
-- Name: audit_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.audit_events (
    id bigint NOT NULL,
    tenant_id uuid,
    event_type character varying(64) NOT NULL,
    actor_user_id uuid,
    client_id uuid,
    success boolean DEFAULT true NOT NULL,
    ip_address character varying(64),
    user_agent character varying(512),
    detail jsonb,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE audit_events; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.audit_events IS 'Thin audit trail: login, token issue/revoke, permission changes';


--
-- Name: COLUMN audit_events.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audit_events.id IS 'Primary key (auto-increment)';


--
-- Name: COLUMN audit_events.tenant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audit_events.tenant_id IS 'FK to tenants.id; NULL for platform-level events';


--
-- Name: COLUMN audit_events.event_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audit_events.event_type IS 'Event code, e.g. LOGIN_SUCCESS, LOGIN_FAILURE, TOKEN_ISSUED, TOKEN_REVOKED';


--
-- Name: COLUMN audit_events.actor_user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audit_events.actor_user_id IS 'FK to users.id; user who performed the action';


--
-- Name: COLUMN audit_events.client_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audit_events.client_id IS 'FK to clients.id; OAuth client involved, if any';


--
-- Name: COLUMN audit_events.success; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audit_events.success IS 'Whether the action succeeded';


--
-- Name: COLUMN audit_events.ip_address; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audit_events.ip_address IS 'Client IP address';


--
-- Name: COLUMN audit_events.user_agent; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audit_events.user_agent IS 'Client User-Agent header';


--
-- Name: COLUMN audit_events.detail; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audit_events.detail IS 'Optional JSON detail payload';


--
-- Name: COLUMN audit_events.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audit_events.created_at IS 'Event time';


--
-- Name: audit_events_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.audit_events_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: audit_events_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.audit_events_id_seq OWNED BY public.audit_events.id;


--
-- Name: authorization_codes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.authorization_codes (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    tenant_id uuid NOT NULL,
    user_id uuid NOT NULL,
    client_id uuid NOT NULL,
    code_hash character varying(128) NOT NULL,
    redirect_uri character varying(1024) NOT NULL,
    scopes text,
    nonce character varying(128),
    code_challenge character varying(128),
    code_challenge_method character varying(16),
    expires_at timestamp with time zone NOT NULL,
    consumed_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE authorization_codes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.authorization_codes IS 'OAuth authorization codes; consume-once, PKCE S256';


--
-- Name: COLUMN authorization_codes.scopes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.authorization_codes.scopes IS 'Space-separated requested OAuth scopes at authorize time';


--
-- Name: client_redirect_uris; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.client_redirect_uris (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    client_id uuid NOT NULL,
    redirect_uri character varying(1024) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE client_redirect_uris; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.client_redirect_uris IS 'Allowed OAuth redirect URIs per client';


--
-- Name: COLUMN client_redirect_uris.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.client_redirect_uris.id IS 'Primary key (UUID)';


--
-- Name: COLUMN client_redirect_uris.client_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.client_redirect_uris.client_id IS 'FK to clients.id';


--
-- Name: COLUMN client_redirect_uris.redirect_uri; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.client_redirect_uris.redirect_uri IS 'Allowed redirect URI for authorization_code callback';


--
-- Name: COLUMN client_redirect_uris.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.client_redirect_uris.created_at IS 'Record creation time';


--
-- Name: client_scopes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.client_scopes (
    client_id uuid NOT NULL,
    permission_id uuid NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE client_scopes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.client_scopes IS 'Scopes a client is allowed to request';


--
-- Name: COLUMN client_scopes.client_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.client_scopes.client_id IS 'FK to clients.id';


--
-- Name: COLUMN client_scopes.permission_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.client_scopes.permission_id IS 'FK to permissions.id (kind=SCOPE or API)';


--
-- Name: COLUMN client_scopes.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.client_scopes.created_at IS 'Record creation time';


--
-- Name: clients; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.clients (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    tenant_id uuid NOT NULL,
    app_id uuid,
    client_id character varying(128) NOT NULL,
    client_secret_hash character varying(255),
    client_type character varying(32) NOT NULL,
    name character varying(256) NOT NULL,
    description character varying(512),
    grant_types character varying(256) NOT NULL,
    require_pkce boolean DEFAULT false NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT chk_clients_client_type CHECK (((client_type)::text = ANY ((ARRAY['PUBLIC'::character varying, 'CONFIDENTIAL'::character varying])::text[])))
);


--
-- Name: TABLE clients; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.clients IS 'OAuth2/OIDC clients scoped to a tenant';


--
-- Name: COLUMN clients.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.id IS 'Primary key (UUID); internal client record id';


--
-- Name: COLUMN clients.tenant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.tenant_id IS 'FK to tenants.id; client belongs to this tenant';


--
-- Name: COLUMN clients.app_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.app_id IS 'FK to apps.id; OAuth client belongs to this business app';


--
-- Name: COLUMN clients.client_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.client_id IS 'OAuth client_id string; unique within tenant';


--
-- Name: COLUMN clients.client_secret_hash; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.client_secret_hash IS 'Hashed client secret; required for CONFIDENTIAL clients';


--
-- Name: COLUMN clients.client_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.client_type IS 'PUBLIC=SPA/PKCE CONFIDENTIAL=server-side';


--
-- Name: COLUMN clients.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.name IS 'Client display name';


--
-- Name: COLUMN clients.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.description IS 'Optional description';


--
-- Name: COLUMN clients.grant_types; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.grant_types IS 'Comma-separated OAuth grant types, e.g. authorization_code,refresh_token';


--
-- Name: COLUMN clients.require_pkce; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.require_pkce IS 'Whether authorization_code flow must use PKCE';


--
-- Name: COLUMN clients.enabled; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.enabled IS 'Whether client is allowed to authenticate';


--
-- Name: COLUMN clients.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.created_at IS 'Record creation time';


--
-- Name: COLUMN clients.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.clients.updated_at IS 'Last update time';


--
-- Name: credentials; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.credentials (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    user_id uuid NOT NULL,
    type character varying(32) NOT NULL,
    secret_hash character varying(255) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT chk_credentials_type CHECK (((type)::text = 'PASSWORD'::text))
);


--
-- Name: TABLE credentials; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.credentials IS 'Local credentials separated from federated identities';


--
-- Name: COLUMN credentials.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.credentials.id IS 'Primary key (UUID)';


--
-- Name: COLUMN credentials.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.credentials.user_id IS 'FK to users.id';


--
-- Name: COLUMN credentials.type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.credentials.type IS 'Credential type; phase-1: PASSWORD only';


--
-- Name: COLUMN credentials.secret_hash; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.credentials.secret_hash IS 'BCrypt (or similar) hash; never store plaintext';


--
-- Name: COLUMN credentials.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.credentials.created_at IS 'Record creation time';


--
-- Name: COLUMN credentials.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.credentials.updated_at IS 'Last update time (e.g. password change)';


--
-- Name: dingtalk_departments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dingtalk_departments (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    ding_dept_id bigint NOT NULL,
    parent_ding_dept_id bigint,
    name character varying(256) NOT NULL,
    dept_order integer DEFAULT 0 NOT NULL,
    status character varying(32) DEFAULT 'ACTIVE'::character varying NOT NULL,
    remark text,
    synced_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    manager_userids text,
    CONSTRAINT chk_dingtalk_departments_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'DISABLED'::character varying])::text[])))
);


--
-- Name: TABLE dingtalk_departments; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.dingtalk_departments IS 'DingTalk department mirror; soft-disable when missing from sync';


--
-- Name: COLUMN dingtalk_departments.ding_dept_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_departments.ding_dept_id IS 'DingTalk dept_id; generally not reused after delete';


--
-- Name: COLUMN dingtalk_departments.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_departments.status IS 'ACTIVE=present in DingTalk DISABLED=missing from last sync';


--
-- Name: COLUMN dingtalk_departments.remark; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_departments.remark IS 'Disable / sync notes';


--
-- Name: COLUMN dingtalk_departments.manager_userids; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_departments.manager_userids IS 'JSON array of DingTalk userids from department/get dept_manager_userid_list (may be several); NULL = never fetched';


--
-- Name: dingtalk_org_import_batches; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dingtalk_org_import_batches (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    tenant_id uuid NOT NULL,
    operator_user_id uuid,
    operator_name character varying(256),
    status character varying(32) NOT NULL,
    started_at timestamp with time zone DEFAULT now() NOT NULL,
    finished_at timestamp with time zone,
    units_created integer DEFAULT 0 NOT NULL,
    units_linked integer DEFAULT 0 NOT NULL,
    users_created integer DEFAULT 0 NOT NULL,
    users_linked integer DEFAULT 0 NOT NULL,
    users_skipped integer DEFAULT 0 NOT NULL,
    memberships_added integer DEFAULT 0 NOT NULL,
    detail text,
    error_message text,
    CONSTRAINT chk_dingtalk_org_import_batches_status CHECK (((status)::text = ANY ((ARRAY['RUNNING'::character varying, 'SUCCESS'::character varying, 'FAILED'::character varying])::text[])))
);


--
-- Name: TABLE dingtalk_org_import_batches; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.dingtalk_org_import_batches IS 'Admin console DingTalk org import batches';


--
-- Name: COLUMN dingtalk_org_import_batches.detail; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_org_import_batches.detail IS 'JSON: per-unit / per-user results incl. skip reasons';


--
-- Name: dingtalk_org_import_members; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dingtalk_org_import_members (
    org_unit_id uuid NOT NULL,
    ding_userid character varying(64) NOT NULL,
    user_id uuid,
    included boolean NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    membership_added boolean DEFAULT false NOT NULL
);


--
-- Name: TABLE dingtalk_org_import_members; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.dingtalk_org_import_members IS 'DingTalk member baseline of imported org units';


--
-- Name: COLUMN dingtalk_org_import_members.membership_added; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_org_import_members.membership_added IS 'TRUE = the IAM org membership was added by the import (or by applying MEMBER_JOINED); FALSE = it existed before (kept on MEMBER_LEFT)';


--
-- Name: dingtalk_org_import_pending_changes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dingtalk_org_import_pending_changes (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    tenant_id uuid NOT NULL,
    org_unit_id uuid NOT NULL,
    ding_dept_id bigint NOT NULL,
    change_type character varying(32) NOT NULL,
    subject_key character varying(128) DEFAULT ''::character varying NOT NULL,
    ding_userid character varying(64),
    summary text,
    old_value text,
    new_value text,
    status character varying(32) DEFAULT 'PENDING'::character varying NOT NULL,
    detected_at timestamp with time zone DEFAULT now() NOT NULL,
    detected_run_id uuid,
    resolved_by uuid,
    resolved_at timestamp with time zone,
    resolution_note text,
    CONSTRAINT chk_dingtalk_org_import_pc_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPLIED'::character varying, 'DISMISSED'::character varying, 'OBSOLETE'::character varying])::text[]))),
    CONSTRAINT chk_dingtalk_org_import_pc_type CHECK (((change_type)::text = ANY ((ARRAY['DEPT_RENAMED'::character varying, 'DEPT_MOVED'::character varying, 'DEPT_REMOVED'::character varying, 'MEMBER_JOINED'::character varying, 'MEMBER_LEFT'::character varying])::text[])))
);


--
-- Name: TABLE dingtalk_org_import_pending_changes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.dingtalk_org_import_pending_changes IS 'DingTalk-side changes of imported org units, waiting for admin confirmation (never auto-applied)';


--
-- Name: dingtalk_org_import_units; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dingtalk_org_import_units (
    org_unit_id uuid NOT NULL,
    tenant_id uuid NOT NULL,
    ding_dept_id bigint NOT NULL,
    import_mode character varying(16) NOT NULL,
    ding_name character varying(256),
    ding_parent_dept_id bigint,
    ding_status character varying(32) DEFAULT 'ACTIVE'::character varying NOT NULL,
    protected boolean DEFAULT true NOT NULL,
    batch_id uuid,
    imported_by uuid,
    imported_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT chk_dingtalk_org_import_units_mode CHECK (((import_mode)::text = ANY ((ARRAY['CREATED'::character varying, 'LINKED'::character varying])::text[])))
);


--
-- Name: TABLE dingtalk_org_import_units; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.dingtalk_org_import_units IS 'Org units imported from DingTalk in the admin console; protected = automatic sync never changes their name/hierarchy/members';


--
-- Name: COLUMN dingtalk_org_import_units.ding_dept_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_org_import_units.ding_dept_id IS 'Source DingTalk dept_id';


--
-- Name: COLUMN dingtalk_org_import_units.ding_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_org_import_units.ding_name IS 'DingTalk dept name baseline (last imported/confirmed), not the IAM name';


--
-- Name: COLUMN dingtalk_org_import_units.ding_parent_dept_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_org_import_units.ding_parent_dept_id IS 'DingTalk parent dept_id baseline';


--
-- Name: dingtalk_org_sync_runs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dingtalk_org_sync_runs (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    trigger_type character varying(32) NOT NULL,
    status character varying(32) NOT NULL,
    started_at timestamp with time zone DEFAULT now() NOT NULL,
    finished_at timestamp with time zone,
    dept_upserted integer DEFAULT 0 NOT NULL,
    user_upserted integer DEFAULT 0 NOT NULL,
    dept_disabled integer DEFAULT 0 NOT NULL,
    user_disabled integer DEFAULT 0 NOT NULL,
    api_calls integer DEFAULT 0 NOT NULL,
    error_message text,
    triggered_by uuid,
    triggered_by_name character varying(256),
    units_created integer,
    units_updated integer,
    units_disabled integer,
    users_matched integer,
    memberships_added integer,
    memberships_removed integer,
    pending_changes integer,
    CONSTRAINT chk_dingtalk_org_sync_runs_status CHECK (((status)::text = ANY ((ARRAY['RUNNING'::character varying, 'SUCCESS'::character varying, 'FAILED'::character varying, 'SKIPPED'::character varying])::text[])))
);


--
-- Name: TABLE dingtalk_org_sync_runs; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.dingtalk_org_sync_runs IS 'DingTalk org sync run history / concurrency guard';


--
-- Name: COLUMN dingtalk_org_sync_runs.triggered_by; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_org_sync_runs.triggered_by IS 'IAM user id who triggered a MANUAL run; NULL for SCHEDULED';


--
-- Name: COLUMN dingtalk_org_sync_runs.units_created; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_org_sync_runs.units_created IS 'Formal mapping: org units created (NULL = mapping disabled/failed)';


--
-- Name: COLUMN dingtalk_org_sync_runs.pending_changes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_org_sync_runs.pending_changes IS 'New pending changes detected for imported (protected) org units';


--
-- Name: dingtalk_user_departments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dingtalk_user_departments (
    ding_userid character varying(64) NOT NULL,
    ding_dept_id bigint NOT NULL,
    is_leader boolean DEFAULT false NOT NULL,
    dept_order integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE dingtalk_user_departments; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.dingtalk_user_departments IS 'DingTalk user-department membership mirror';


--
-- Name: dingtalk_users; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dingtalk_users (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    ding_userid character varying(64) NOT NULL,
    union_id character varying(128),
    open_id character varying(128),
    name character varying(128) NOT NULL,
    mobile character varying(32),
    email character varying(256),
    org_email character varying(256),
    job_number character varying(64),
    title character varying(128),
    avatar character varying(512),
    hired_date character varying(32),
    ding_active boolean,
    admin boolean,
    boss boolean,
    status character varying(32) DEFAULT 'ACTIVE'::character varying NOT NULL,
    remark text,
    synced_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    manager_userid character varying(64),
    CONSTRAINT chk_dingtalk_users_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'DISABLED'::character varying])::text[])))
);


--
-- Name: TABLE dingtalk_users; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.dingtalk_users IS 'DingTalk employee mirror; soft-disable when missing from sync';


--
-- Name: COLUMN dingtalk_users.ding_userid; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_users.ding_userid IS 'DingTalk userid; stable primary business key, not reused';


--
-- Name: COLUMN dingtalk_users.job_number; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_users.job_number IS 'Employee no; may be reused — do not treat as unique key';


--
-- Name: COLUMN dingtalk_users.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_users.status IS 'ACTIVE=present in DingTalk DISABLED=missing from last sync';


--
-- Name: COLUMN dingtalk_users.manager_userid; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.dingtalk_users.manager_userid IS 'DingTalk direct manager userid (manager_userid); only present when configured in DingTalk admin';


--
-- Name: email_verification_codes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.email_verification_codes (
    email character varying(256) NOT NULL,
    purpose character varying(32) NOT NULL,
    code_hash character varying(255) NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    sent_at timestamp with time zone NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    failed_attempts integer DEFAULT 0 NOT NULL,
    CONSTRAINT chk_email_verification_purpose CHECK (((purpose)::text = ANY ((ARRAY['ACTIVATION'::character varying, 'PASSWORD_RESET'::character varying])::text[])))
);


--
-- Name: TABLE email_verification_codes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.email_verification_codes IS 'Email OTP hashes shared across IAM instances; one active code per email+purpose';


--
-- Name: COLUMN email_verification_codes.email; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.email_verification_codes.email IS 'Normalized lowercase email';


--
-- Name: COLUMN email_verification_codes.purpose; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.email_verification_codes.purpose IS 'ACTIVATION | PASSWORD_RESET';


--
-- Name: COLUMN email_verification_codes.code_hash; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.email_verification_codes.code_hash IS 'BCrypt hash of the 6-digit code; never store plaintext';


--
-- Name: COLUMN email_verification_codes.expires_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.email_verification_codes.expires_at IS 'Code expiry time';


--
-- Name: COLUMN email_verification_codes.sent_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.email_verification_codes.sent_at IS 'Last send time; used for resend throttle';


--
-- Name: COLUMN email_verification_codes.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.email_verification_codes.created_at IS 'Record creation time';


--
-- Name: COLUMN email_verification_codes.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.email_verification_codes.updated_at IS 'Last update time';


--
-- Name: COLUMN email_verification_codes.failed_attempts; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.email_verification_codes.failed_attempts IS 'Wrong OTP guesses; row is deleted at 5';


--
-- Name: feature_api_bindings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.feature_api_bindings (
    source_permission_id uuid NOT NULL,
    api_permission_id uuid NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT chk_feature_api_bindings_distinct CHECK ((source_permission_id <> api_permission_id))
);


--
-- Name: TABLE feature_api_bindings; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.feature_api_bindings IS 'MENU/BUTTON（功能）绑定的 API；用户持有源码时 JWT/鉴权自动包含这些 API';


--
-- Name: federated_identities; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.federated_identities (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    user_id uuid NOT NULL,
    provider character varying(64) NOT NULL,
    subject character varying(256) NOT NULL,
    email character varying(256),
    profile_snapshot jsonb,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT chk_federated_identities_provider CHECK (((provider)::text = ANY ((ARRAY['FXIAOKE'::character varying, 'DINGTALK'::character varying])::text[])))
);


--
-- Name: TABLE federated_identities; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.federated_identities IS 'External IdP links (Fxiaoke, DingTalk, ...)';


--
-- Name: COLUMN federated_identities.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.federated_identities.id IS 'Primary key (UUID)';


--
-- Name: COLUMN federated_identities.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.federated_identities.user_id IS 'FK to users.id';


--
-- Name: COLUMN federated_identities.provider; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.federated_identities.provider IS 'IdP code: FXIAOKE | DINGTALK';


--
-- Name: COLUMN federated_identities.subject; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.federated_identities.subject IS 'IdP subject identifier, e.g. DingTalk unionId or Fxiaoke openUserId';


--
-- Name: COLUMN federated_identities.email; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.federated_identities.email IS 'Email returned by IdP at last login';


--
-- Name: COLUMN federated_identities.profile_snapshot; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.federated_identities.profile_snapshot IS 'Optional JSON snapshot of IdP profile payload';


--
-- Name: COLUMN federated_identities.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.federated_identities.created_at IS 'Record creation time';


--
-- Name: COLUMN federated_identities.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.federated_identities.updated_at IS 'Last update time (e.g. last SSO sync)';


--
-- Name: org_units; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.org_units (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    tenant_id uuid NOT NULL,
    parent_id uuid,
    code character varying(128) NOT NULL,
    name character varying(256) NOT NULL,
    path character varying(1024) NOT NULL,
    depth integer DEFAULT 0 NOT NULL,
    sort_order integer DEFAULT 0 NOT NULL,
    leader_user_id uuid,
    status character varying(32) DEFAULT 'ACTIVE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    ding_dept_id bigint,
    CONSTRAINT chk_org_units_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'DISABLED'::character varying])::text[])))
);


--
-- Name: TABLE org_units; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.org_units IS 'Department / org tree within a tenant';


--
-- Name: COLUMN org_units.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.id IS 'Primary key (UUID)';


--
-- Name: COLUMN org_units.tenant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.tenant_id IS 'FK to tenants.id; org unit belongs to this tenant';


--
-- Name: COLUMN org_units.parent_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.parent_id IS 'FK to parent org_units.id; NULL for root node';


--
-- Name: COLUMN org_units.code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.code IS 'Stable org unit code; unique within tenant';


--
-- Name: COLUMN org_units.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.name IS 'Org unit display name';


--
-- Name: COLUMN org_units.path; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.path IS 'Materialized path for subtree queries, e.g. /root/sales/east';


--
-- Name: COLUMN org_units.depth; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.depth IS 'Tree depth; root=0';


--
-- Name: COLUMN org_units.sort_order; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.sort_order IS 'Sibling sort order within same parent';


--
-- Name: COLUMN org_units.leader_user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.leader_user_id IS 'Optional org unit leader for dept-scoped access';


--
-- Name: COLUMN org_units.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.status IS 'ACTIVE=enabled DISABLED=disabled';


--
-- Name: COLUMN org_units.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.created_at IS 'Record creation time';


--
-- Name: COLUMN org_units.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.updated_at IS 'Last update time';


--
-- Name: COLUMN org_units.ding_dept_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.org_units.ding_dept_id IS 'DingTalk dept_id this org unit is synced from; NULL = manually maintained unit';


--
-- Name: permission_group_items; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.permission_group_items (
    group_id uuid NOT NULL,
    permission_id uuid NOT NULL
);


--
-- Name: permission_groups; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.permission_groups (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    code character varying(128) NOT NULL,
    name character varying(256) NOT NULL,
    description character varying(512),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE permission_groups; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.permission_groups IS 'Named bundles of permissions; not tenant-scoped';


--
-- Name: permissions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.permissions (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    code character varying(128) NOT NULL,
    name character varying(256) NOT NULL,
    kind character varying(32) NOT NULL,
    description character varying(512),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    app_code character varying(128),
    gateway_audience character varying(32),
    auto_grant_on_app_access boolean DEFAULT false NOT NULL,
    privileged_machine_only boolean DEFAULT false NOT NULL,
    risk_level character varying(16),
    CONSTRAINT chk_permissions_kind CHECK (((kind)::text = ANY ((ARRAY['SCOPE'::character varying, 'API'::character varying, 'MENU'::character varying, 'BUTTON'::character varying])::text[])))
);


--
-- Name: TABLE permissions; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.permissions IS 'Global permission / scope catalog (not tenant-scoped)';


--
-- Name: COLUMN permissions.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.id IS 'Primary key (UUID)';


--
-- Name: COLUMN permissions.code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.code IS 'Stable permission code, e.g. desk.tasks.read; globally unique';


--
-- Name: COLUMN permissions.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.name IS 'Permission display name';


--
-- Name: COLUMN permissions.kind; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.kind IS 'SCOPE=OIDC scope API=endpoint MENU=menu BUTTON=button';


--
-- Name: COLUMN permissions.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.description IS 'Optional description';


--
-- Name: COLUMN permissions.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.created_at IS 'Record creation time';


--
-- Name: COLUMN permissions.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.updated_at IS 'Last update time';


--
-- Name: COLUMN permissions.app_code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.app_code IS '所属业务应用编码，对齐 apps.code；NULL=平台/全局（如 openid）。非租户 apps.id，因权限目录跨租户共享。';


--
-- Name: COLUMN permissions.gateway_audience; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.gateway_audience IS 'ai | mcp when kind=SCOPE; drives gateway scope catalog dynamically';


--
-- Name: COLUMN permissions.auto_grant_on_app_access; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.auto_grant_on_app_access IS 'Whether app assignment/openness derives this SCOPE when no explicit role SCOPE is assigned';


--
-- Name: COLUMN permissions.privileged_machine_only; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.privileged_machine_only IS 'True = machine/agent key only (never human token exchange or tenant RBAC)';


--
-- Name: COLUMN permissions.risk_level; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.permissions.risk_level IS 'READ | PROPOSE | WRITE | PRIVILEGED';


--
-- Name: refresh_tokens; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.refresh_tokens (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    tenant_id uuid,
    user_id uuid NOT NULL,
    client_id uuid,
    token_hash character varying(128) NOT NULL,
    scopes text,
    expires_at timestamp with time zone NOT NULL,
    revoked_at timestamp with time zone,
    parent_id uuid,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    audience character varying(64),
    app character varying(128),
    auth_method character varying(32),
    family_id uuid
);


--
-- Name: TABLE refresh_tokens; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.refresh_tokens IS 'Persisted refresh tokens (hash only); access tokens are JWT and not stored';


--
-- Name: COLUMN refresh_tokens.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.id IS 'Primary key (UUID)';


--
-- Name: COLUMN refresh_tokens.tenant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.tenant_id IS 'FK to tenants.id; token issued in this tenant context';


--
-- Name: COLUMN refresh_tokens.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.user_id IS 'FK to users.id; token owner';


--
-- Name: COLUMN refresh_tokens.client_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.client_id IS 'OAuth client; NULL for portal password/SSO login until Phase B clients are used';


--
-- Name: COLUMN refresh_tokens.token_hash; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.token_hash IS 'SHA-256 (or similar) hash of refresh token value';


--
-- Name: COLUMN refresh_tokens.scopes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.scopes IS 'Space-separated granted scopes at issue time (full permission list)';


--
-- Name: COLUMN refresh_tokens.expires_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.expires_at IS 'Token expiration time';


--
-- Name: COLUMN refresh_tokens.revoked_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.revoked_at IS 'Revocation time; NULL if still valid';


--
-- Name: COLUMN refresh_tokens.parent_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.parent_id IS 'Previous refresh token id when rotating';


--
-- Name: COLUMN refresh_tokens.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.created_at IS 'Record creation time';


--
-- Name: COLUMN refresh_tokens.audience; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.audience IS 'Access-token aud bound to this refresh (portal|demo|ai|mcp)';


--
-- Name: COLUMN refresh_tokens.app; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.app IS 'Optional app code restored on refresh';


--
-- Name: COLUMN refresh_tokens.auth_method; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.auth_method IS 'Original login method preserved across refresh (pwd/dingtalk/fxiaoke/oauth)';


--
-- Name: COLUMN refresh_tokens.family_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.refresh_tokens.family_id IS 'Refresh token rotation family root id for reuse detection';


--
-- Name: revoked_jtis; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.revoked_jtis (
    jti character varying(64) NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    revoked_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE revoked_jtis; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.revoked_jtis IS 'Logout denylist for access-token jti until natural expiry';


--
-- Name: role_permission_groups; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.role_permission_groups (
    role_id uuid NOT NULL,
    group_id uuid NOT NULL,
    granted_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: role_permissions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.role_permissions (
    role_id uuid NOT NULL,
    permission_id uuid NOT NULL,
    granted_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE role_permissions; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.role_permissions IS 'Role to permission grants';


--
-- Name: COLUMN role_permissions.role_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.role_permissions.role_id IS 'FK to roles.id';


--
-- Name: COLUMN role_permissions.permission_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.role_permissions.permission_id IS 'FK to permissions.id';


--
-- Name: COLUMN role_permissions.granted_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.role_permissions.granted_at IS 'When permission was granted to role';


--
-- Name: roles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.roles (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    tenant_id uuid NOT NULL,
    app_id uuid,
    includes_role_id uuid,
    code character varying(128) NOT NULL,
    name character varying(256) NOT NULL,
    description character varying(512),
    data_scope character varying(32) DEFAULT 'SELF'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    source character varying(16) DEFAULT 'ADMIN'::character varying NOT NULL,
    created_by uuid,
    CONSTRAINT chk_roles_data_scope CHECK (((data_scope)::text = ANY ((ARRAY['SELF'::character varying, 'SUBORDINATES'::character varying, 'DEPT'::character varying, 'DEPT_AND_CHILDREN'::character varying, 'TENANT'::character varying])::text[]))),
    CONSTRAINT chk_roles_source CHECK (((source)::text = ANY ((ARRAY['SYSTEM'::character varying, 'ADMIN'::character varying, 'USER'::character varying])::text[])))
);


--
-- Name: TABLE roles; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.roles IS 'Tenant-scoped roles; app_id NULL = tenant-wide (realm), non-null = app-scoped (client role)';


--
-- Name: COLUMN roles.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.id IS 'Primary key (UUID)';


--
-- Name: COLUMN roles.tenant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.tenant_id IS 'FK to tenants.id; role belongs to this tenant';


--
-- Name: COLUMN roles.app_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.app_id IS 'FK to apps.id; NULL = tenant-wide role applies in every assigned app';


--
-- Name: COLUMN roles.includes_role_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.includes_role_id IS 'Role whose permissions are inherited by this role';


--
-- Name: COLUMN roles.code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.code IS 'Stable role code; unique within tenant+app scope';


--
-- Name: COLUMN roles.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.name IS 'Role display name';


--
-- Name: COLUMN roles.description; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.description IS 'Optional description';


--
-- Name: COLUMN roles.data_scope; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.data_scope IS 'Default data visibility: SELF | SUBORDINATES | DEPT | DEPT_AND_CHILDREN | TENANT';


--
-- Name: COLUMN roles.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.created_at IS 'Record creation time';


--
-- Name: COLUMN roles.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.updated_at IS 'Last update time';


--
-- Name: COLUMN roles.source; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.source IS 'SYSTEM = built-in (seeded by migrations, referenced by code); ADMIN = created in IAM console; USER = created by a business user via delegated API';


--
-- Name: COLUMN roles.created_by; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.roles.created_by IS 'FK to users.id of the creator; NULL for seeded or historical roles';


--
-- Name: sso_states; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.sso_states (
    state character varying(128) NOT NULL,
    provider character varying(64) NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    consumed_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT chk_sso_states_provider CHECK (((provider)::text = ANY ((ARRAY['FXIAOKE'::character varying, 'DINGTALK'::character varying])::text[])))
);


--
-- Name: TABLE sso_states; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.sso_states IS 'Federated SSO CSRF state; consume-once';


--
-- Name: tenant_memberships; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.tenant_memberships (
    tenant_id uuid NOT NULL,
    user_id uuid NOT NULL,
    is_primary boolean DEFAULT false NOT NULL,
    status character varying(32) DEFAULT 'ACTIVE'::character varying NOT NULL,
    joined_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT chk_tenant_memberships_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'DISABLED'::character varying])::text[])))
);


--
-- Name: TABLE tenant_memberships; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.tenant_memberships IS 'User belongs to tenant(s); one user may join multiple tenants';


--
-- Name: COLUMN tenant_memberships.tenant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenant_memberships.tenant_id IS 'FK to tenants.id';


--
-- Name: COLUMN tenant_memberships.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenant_memberships.user_id IS 'FK to users.id';


--
-- Name: COLUMN tenant_memberships.is_primary; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenant_memberships.is_primary IS 'Default tenant for login context when not specified';


--
-- Name: COLUMN tenant_memberships.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenant_memberships.status IS 'ACTIVE=member DISABLED=membership revoked';


--
-- Name: COLUMN tenant_memberships.joined_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenant_memberships.joined_at IS 'When user joined this tenant';


--
-- Name: tenants; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.tenants (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    code character varying(64) NOT NULL,
    name character varying(256) NOT NULL,
    status character varying(32) DEFAULT 'ACTIVE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT chk_tenants_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'DISABLED'::character varying])::text[])))
);


--
-- Name: TABLE tenants; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.tenants IS 'Tenant / realm; top-level isolation boundary';


--
-- Name: COLUMN tenants.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenants.id IS 'Primary key (UUID)';


--
-- Name: COLUMN tenants.code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenants.code IS 'Stable tenant code, globally unique';


--
-- Name: COLUMN tenants.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenants.name IS 'Tenant display name';


--
-- Name: COLUMN tenants.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenants.status IS 'ACTIVE=enabled DISABLED=disabled';


--
-- Name: COLUMN tenants.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenants.created_at IS 'Record creation time';


--
-- Name: COLUMN tenants.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.tenants.updated_at IS 'Last update time';


--
-- Name: user_app_assignments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_app_assignments (
    tenant_id uuid NOT NULL,
    user_id uuid NOT NULL,
    app_id uuid NOT NULL,
    granted_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE user_app_assignments; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.user_app_assignments IS 'Explicit user-to-app access grants (Okta-style app assignment)';


--
-- Name: COLUMN user_app_assignments.tenant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_app_assignments.tenant_id IS 'FK to tenants.id';


--
-- Name: COLUMN user_app_assignments.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_app_assignments.user_id IS 'FK to users.id';


--
-- Name: COLUMN user_app_assignments.app_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_app_assignments.app_id IS 'FK to apps.id';


--
-- Name: COLUMN user_app_assignments.granted_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_app_assignments.granted_at IS 'When app access was granted';


--
-- Name: user_external_ids; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_external_ids (
    user_id uuid NOT NULL,
    tenant_id uuid NOT NULL,
    system character varying(64) NOT NULL,
    external_id character varying(256) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE user_external_ids; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.user_external_ids IS 'Maps IAM user to app-native IDs; not an IdP table';


--
-- Name: COLUMN user_external_ids.system; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_external_ids.system IS 'Calling system code, for example app-a. Allowed values are configured in the application, not in this table.';


--
-- Name: user_org_memberships; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_org_memberships (
    tenant_id uuid NOT NULL,
    user_id uuid NOT NULL,
    org_unit_id uuid NOT NULL,
    is_primary boolean DEFAULT false NOT NULL,
    joined_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE user_org_memberships; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.user_org_memberships IS 'User belongs to org unit(s) within a tenant';


--
-- Name: COLUMN user_org_memberships.tenant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_org_memberships.tenant_id IS 'FK to tenants.id; must match org_units.tenant_id';


--
-- Name: COLUMN user_org_memberships.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_org_memberships.user_id IS 'FK to users.id';


--
-- Name: COLUMN user_org_memberships.org_unit_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_org_memberships.org_unit_id IS 'FK to org_units.id';


--
-- Name: COLUMN user_org_memberships.is_primary; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_org_memberships.is_primary IS 'Primary department for this user in tenant';


--
-- Name: COLUMN user_org_memberships.joined_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_org_memberships.joined_at IS 'When user joined this org unit';


--
-- Name: user_roles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_roles (
    tenant_id uuid NOT NULL,
    user_id uuid NOT NULL,
    role_id uuid NOT NULL,
    granted_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE user_roles; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.user_roles IS 'User role assignment within a tenant';


--
-- Name: COLUMN user_roles.tenant_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_roles.tenant_id IS 'FK to tenants.id; assignment scope';


--
-- Name: COLUMN user_roles.user_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_roles.user_id IS 'FK to users.id';


--
-- Name: COLUMN user_roles.role_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_roles.role_id IS 'FK to roles.id';


--
-- Name: COLUMN user_roles.granted_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.user_roles.granted_at IS 'When role was granted to user';


--
-- Name: users; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.users (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    username character varying(128),
    display_name character varying(128) NOT NULL,
    email character varying(256),
    phone character varying(32),
    status character varying(32) DEFAULT 'ACTIVE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    user_type character varying(16) DEFAULT 'HUMAN'::character varying NOT NULL,
    CONSTRAINT chk_users_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'DISABLED'::character varying])::text[]))),
    CONSTRAINT chk_users_user_type CHECK (((user_type)::text = ANY ((ARRAY['HUMAN'::character varying, 'SYSTEM'::character varying])::text[])))
);


--
-- Name: TABLE users; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.users IS 'Global user subject; JWT sub = users.id';


--
-- Name: COLUMN users.id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.users.id IS 'Stable subject UUID across tenants';


--
-- Name: COLUMN users.username; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.users.username IS 'Optional local login name; globally unique when set';


--
-- Name: COLUMN users.display_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.users.display_name IS 'Display name shown in UI and token profile';


--
-- Name: COLUMN users.email; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.users.email IS 'Primary email; globally unique when set';


--
-- Name: COLUMN users.phone; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.users.phone IS 'Optional mobile phone number';


--
-- Name: COLUMN users.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.users.status IS 'ACTIVE=enabled DISABLED=disabled';


--
-- Name: COLUMN users.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.users.created_at IS 'Record creation time';


--
-- Name: COLUMN users.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.users.updated_at IS 'Last update time';


--
-- Name: COLUMN users.user_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.users.user_type IS 'HUMAN = real person (default); SYSTEM = non-human system account: password login only, never matched/bound by DingTalk/Fxiaoke, cannot be disabled or lose platform.admin';


--
-- Name: admin_audit_logs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.admin_audit_logs ALTER COLUMN id SET DEFAULT nextval('public.admin_audit_logs_id_seq'::regclass);


--
-- Name: audit_events id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_events ALTER COLUMN id SET DEFAULT nextval('public.audit_events_id_seq'::regclass);


--
-- Name: admin_audit_logs admin_audit_logs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.admin_audit_logs
    ADD CONSTRAINT admin_audit_logs_pkey PRIMARY KEY (id);


--
-- Name: agent_api_keys agent_api_keys_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agent_api_keys
    ADD CONSTRAINT agent_api_keys_pkey PRIMARY KEY (id);


--
-- Name: agents agents_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agents
    ADD CONSTRAINT agents_pkey PRIMARY KEY (id);


--
-- Name: apps apps_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.apps
    ADD CONSTRAINT apps_pkey PRIMARY KEY (id);


--
-- Name: audit_events audit_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_events
    ADD CONSTRAINT audit_events_pkey PRIMARY KEY (id);


--
-- Name: authorization_codes authorization_codes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.authorization_codes
    ADD CONSTRAINT authorization_codes_pkey PRIMARY KEY (id);


--
-- Name: client_redirect_uris client_redirect_uris_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.client_redirect_uris
    ADD CONSTRAINT client_redirect_uris_pkey PRIMARY KEY (id);


--
-- Name: client_scopes client_scopes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.client_scopes
    ADD CONSTRAINT client_scopes_pkey PRIMARY KEY (client_id, permission_id);


--
-- Name: clients clients_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.clients
    ADD CONSTRAINT clients_pkey PRIMARY KEY (id);


--
-- Name: credentials credentials_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.credentials
    ADD CONSTRAINT credentials_pkey PRIMARY KEY (id);


--
-- Name: dingtalk_departments dingtalk_departments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_departments
    ADD CONSTRAINT dingtalk_departments_pkey PRIMARY KEY (id);


--
-- Name: dingtalk_org_import_batches dingtalk_org_import_batches_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_import_batches
    ADD CONSTRAINT dingtalk_org_import_batches_pkey PRIMARY KEY (id);


--
-- Name: dingtalk_org_import_members dingtalk_org_import_members_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_import_members
    ADD CONSTRAINT dingtalk_org_import_members_pkey PRIMARY KEY (org_unit_id, ding_userid);


--
-- Name: dingtalk_org_import_pending_changes dingtalk_org_import_pending_changes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_import_pending_changes
    ADD CONSTRAINT dingtalk_org_import_pending_changes_pkey PRIMARY KEY (id);


--
-- Name: dingtalk_org_import_units dingtalk_org_import_units_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_import_units
    ADD CONSTRAINT dingtalk_org_import_units_pkey PRIMARY KEY (org_unit_id);


--
-- Name: dingtalk_org_sync_runs dingtalk_org_sync_runs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_sync_runs
    ADD CONSTRAINT dingtalk_org_sync_runs_pkey PRIMARY KEY (id);


--
-- Name: dingtalk_user_departments dingtalk_user_departments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_user_departments
    ADD CONSTRAINT dingtalk_user_departments_pkey PRIMARY KEY (ding_userid, ding_dept_id);


--
-- Name: dingtalk_users dingtalk_users_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_users
    ADD CONSTRAINT dingtalk_users_pkey PRIMARY KEY (id);


--
-- Name: feature_api_bindings feature_api_bindings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feature_api_bindings
    ADD CONSTRAINT feature_api_bindings_pkey PRIMARY KEY (source_permission_id, api_permission_id);


--
-- Name: federated_identities federated_identities_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.federated_identities
    ADD CONSTRAINT federated_identities_pkey PRIMARY KEY (id);


--
-- Name: org_units org_units_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.org_units
    ADD CONSTRAINT org_units_pkey PRIMARY KEY (id);


--
-- Name: permission_group_items permission_group_items_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.permission_group_items
    ADD CONSTRAINT permission_group_items_pkey PRIMARY KEY (group_id, permission_id);


--
-- Name: permission_groups permission_groups_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.permission_groups
    ADD CONSTRAINT permission_groups_pkey PRIMARY KEY (id);


--
-- Name: permissions permissions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.permissions
    ADD CONSTRAINT permissions_pkey PRIMARY KEY (id);


--
-- Name: email_verification_codes pk_email_verification_codes; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.email_verification_codes
    ADD CONSTRAINT pk_email_verification_codes PRIMARY KEY (email, purpose);


--
-- Name: refresh_tokens refresh_tokens_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refresh_tokens
    ADD CONSTRAINT refresh_tokens_pkey PRIMARY KEY (id);


--
-- Name: revoked_jtis revoked_jtis_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.revoked_jtis
    ADD CONSTRAINT revoked_jtis_pkey PRIMARY KEY (jti);


--
-- Name: role_permission_groups role_permission_groups_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permission_groups
    ADD CONSTRAINT role_permission_groups_pkey PRIMARY KEY (role_id, group_id);


--
-- Name: role_permissions role_permissions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permissions
    ADD CONSTRAINT role_permissions_pkey PRIMARY KEY (role_id, permission_id);


--
-- Name: roles roles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.roles
    ADD CONSTRAINT roles_pkey PRIMARY KEY (id);


--
-- Name: sso_states sso_states_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sso_states
    ADD CONSTRAINT sso_states_pkey PRIMARY KEY (state);


--
-- Name: tenant_memberships tenant_memberships_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tenant_memberships
    ADD CONSTRAINT tenant_memberships_pkey PRIMARY KEY (tenant_id, user_id);


--
-- Name: tenants tenants_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tenants
    ADD CONSTRAINT tenants_pkey PRIMARY KEY (id);


--
-- Name: agent_api_keys uk_agent_api_keys_hash; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agent_api_keys
    ADD CONSTRAINT uk_agent_api_keys_hash UNIQUE (key_hash);


--
-- Name: agents uk_agents_tenant_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agents
    ADD CONSTRAINT uk_agents_tenant_code UNIQUE (tenant_id, code);


--
-- Name: apps uk_apps_tenant_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.apps
    ADD CONSTRAINT uk_apps_tenant_code UNIQUE (tenant_id, code);


--
-- Name: authorization_codes uk_authorization_codes_hash; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.authorization_codes
    ADD CONSTRAINT uk_authorization_codes_hash UNIQUE (code_hash);


--
-- Name: client_redirect_uris uk_client_redirect_uris; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.client_redirect_uris
    ADD CONSTRAINT uk_client_redirect_uris UNIQUE (client_id, redirect_uri);


--
-- Name: clients uk_clients_tenant_client_id; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.clients
    ADD CONSTRAINT uk_clients_tenant_client_id UNIQUE (tenant_id, client_id);


--
-- Name: dingtalk_departments uk_dingtalk_departments_ding_dept_id; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_departments
    ADD CONSTRAINT uk_dingtalk_departments_ding_dept_id UNIQUE (ding_dept_id);


--
-- Name: dingtalk_org_import_units uk_dingtalk_org_import_units_tenant_dept; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_import_units
    ADD CONSTRAINT uk_dingtalk_org_import_units_tenant_dept UNIQUE (tenant_id, ding_dept_id);


--
-- Name: dingtalk_users uk_dingtalk_users_ding_userid; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_users
    ADD CONSTRAINT uk_dingtalk_users_ding_userid UNIQUE (ding_userid);


--
-- Name: org_units uk_org_units_tenant_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.org_units
    ADD CONSTRAINT uk_org_units_tenant_code UNIQUE (tenant_id, code);


--
-- Name: permission_groups uk_permission_groups_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.permission_groups
    ADD CONSTRAINT uk_permission_groups_code UNIQUE (code);


--
-- Name: permissions uk_permissions_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.permissions
    ADD CONSTRAINT uk_permissions_code UNIQUE (code);


--
-- Name: refresh_tokens uk_refresh_tokens_token_hash; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refresh_tokens
    ADD CONSTRAINT uk_refresh_tokens_token_hash UNIQUE (token_hash);


--
-- Name: tenants uk_tenants_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tenants
    ADD CONSTRAINT uk_tenants_code UNIQUE (code);


--
-- Name: user_app_assignments user_app_assignments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_app_assignments
    ADD CONSTRAINT user_app_assignments_pkey PRIMARY KEY (tenant_id, user_id, app_id);


--
-- Name: user_external_ids user_external_ids_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_external_ids
    ADD CONSTRAINT user_external_ids_pkey PRIMARY KEY (tenant_id, system, external_id);


--
-- Name: user_org_memberships user_org_memberships_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_org_memberships
    ADD CONSTRAINT user_org_memberships_pkey PRIMARY KEY (tenant_id, user_id, org_unit_id);


--
-- Name: user_roles user_roles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_roles
    ADD CONSTRAINT user_roles_pkey PRIMARY KEY (tenant_id, user_id, role_id);


--
-- Name: users users_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (id);


--
-- Name: idx_admin_audit_logs_created_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_admin_audit_logs_created_at ON public.admin_audit_logs USING btree (created_at DESC);


--
-- Name: idx_admin_audit_logs_target; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_admin_audit_logs_target ON public.admin_audit_logs USING btree (target_table, target_table_id);


--
-- Name: idx_admin_audit_logs_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_admin_audit_logs_user_id ON public.admin_audit_logs USING btree (user_id);


--
-- Name: idx_agent_api_keys_agent_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_agent_api_keys_agent_id ON public.agent_api_keys USING btree (agent_id);


--
-- Name: idx_agent_api_keys_tenant_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_agent_api_keys_tenant_id ON public.agent_api_keys USING btree (tenant_id);


--
-- Name: idx_agent_api_keys_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_agent_api_keys_user_id ON public.agent_api_keys USING btree (user_id);


--
-- Name: idx_agents_owner_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_agents_owner_user_id ON public.agents USING btree (owner_user_id);


--
-- Name: idx_agents_tenant_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_agents_tenant_id ON public.agents USING btree (tenant_id);


--
-- Name: idx_apps_tenant_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_apps_tenant_id ON public.apps USING btree (tenant_id);


--
-- Name: idx_audit_events_actor_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_events_actor_user_id ON public.audit_events USING btree (actor_user_id);


--
-- Name: idx_audit_events_created_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_events_created_at ON public.audit_events USING btree (created_at);


--
-- Name: idx_audit_events_created_desc; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_events_created_desc ON public.audit_events USING btree (created_at DESC);


--
-- Name: idx_audit_events_event_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_events_event_type ON public.audit_events USING btree (event_type);


--
-- Name: idx_audit_events_tenant_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_events_tenant_id ON public.audit_events USING btree (tenant_id);


--
-- Name: idx_authorization_codes_expires_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_authorization_codes_expires_at ON public.authorization_codes USING btree (expires_at);


--
-- Name: idx_client_scopes_permission_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_client_scopes_permission_id ON public.client_scopes USING btree (permission_id);


--
-- Name: idx_clients_app_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_clients_app_id ON public.clients USING btree (app_id);


--
-- Name: idx_clients_tenant_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_clients_tenant_id ON public.clients USING btree (tenant_id);


--
-- Name: idx_dingtalk_departments_parent; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_departments_parent ON public.dingtalk_departments USING btree (parent_ding_dept_id);


--
-- Name: idx_dingtalk_departments_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_departments_status ON public.dingtalk_departments USING btree (status);


--
-- Name: idx_dingtalk_org_import_batches_started; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_org_import_batches_started ON public.dingtalk_org_import_batches USING btree (started_at DESC);


--
-- Name: idx_dingtalk_org_import_pc_tenant_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_org_import_pc_tenant_status ON public.dingtalk_org_import_pending_changes USING btree (tenant_id, status, detected_at DESC);


--
-- Name: idx_dingtalk_org_import_units_dept; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_org_import_units_dept ON public.dingtalk_org_import_units USING btree (ding_dept_id);


--
-- Name: idx_dingtalk_org_sync_runs_started; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_org_sync_runs_started ON public.dingtalk_org_sync_runs USING btree (started_at DESC);


--
-- Name: idx_dingtalk_user_departments_dept; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_user_departments_dept ON public.dingtalk_user_departments USING btree (ding_dept_id);


--
-- Name: idx_dingtalk_users_email; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_users_email ON public.dingtalk_users USING btree (email);


--
-- Name: idx_dingtalk_users_job_number; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_users_job_number ON public.dingtalk_users USING btree (job_number);


--
-- Name: idx_dingtalk_users_mobile; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_users_mobile ON public.dingtalk_users USING btree (mobile);


--
-- Name: idx_dingtalk_users_org_email; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_users_org_email ON public.dingtalk_users USING btree (org_email);


--
-- Name: idx_dingtalk_users_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_users_status ON public.dingtalk_users USING btree (status);


--
-- Name: idx_dingtalk_users_union_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dingtalk_users_union_id ON public.dingtalk_users USING btree (union_id);


--
-- Name: idx_email_verification_codes_expires_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_email_verification_codes_expires_at ON public.email_verification_codes USING btree (expires_at);


--
-- Name: idx_feature_api_bindings_api; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_feature_api_bindings_api ON public.feature_api_bindings USING btree (api_permission_id);


--
-- Name: idx_federated_identities_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_federated_identities_user_id ON public.federated_identities USING btree (user_id);


--
-- Name: idx_org_units_parent_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_org_units_parent_id ON public.org_units USING btree (parent_id);


--
-- Name: idx_org_units_path; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_org_units_path ON public.org_units USING btree (tenant_id, path);


--
-- Name: idx_org_units_tenant_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_org_units_tenant_id ON public.org_units USING btree (tenant_id);


--
-- Name: idx_permission_group_items_permission_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_permission_group_items_permission_id ON public.permission_group_items USING btree (permission_id);


--
-- Name: idx_permissions_app_code; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_permissions_app_code ON public.permissions USING btree (app_code);


--
-- Name: idx_permissions_gateway_audience; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_permissions_gateway_audience ON public.permissions USING btree (gateway_audience) WHERE (gateway_audience IS NOT NULL);


--
-- Name: idx_refresh_tokens_client_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_refresh_tokens_client_id ON public.refresh_tokens USING btree (client_id);


--
-- Name: idx_refresh_tokens_expires_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_refresh_tokens_expires_at ON public.refresh_tokens USING btree (expires_at);


--
-- Name: idx_refresh_tokens_family_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_refresh_tokens_family_id ON public.refresh_tokens USING btree (family_id);


--
-- Name: idx_refresh_tokens_tenant_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_refresh_tokens_tenant_id ON public.refresh_tokens USING btree (tenant_id);


--
-- Name: idx_refresh_tokens_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_refresh_tokens_user_id ON public.refresh_tokens USING btree (user_id);


--
-- Name: idx_revoked_jtis_expires_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_revoked_jtis_expires_at ON public.revoked_jtis USING btree (expires_at);


--
-- Name: idx_role_permission_groups_group_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_role_permission_groups_group_id ON public.role_permission_groups USING btree (group_id);


--
-- Name: idx_role_permissions_permission_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_role_permissions_permission_id ON public.role_permissions USING btree (permission_id);


--
-- Name: idx_roles_app_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_roles_app_id ON public.roles USING btree (app_id);


--
-- Name: idx_roles_includes_role_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_roles_includes_role_id ON public.roles USING btree (includes_role_id);


--
-- Name: idx_roles_tenant_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_roles_tenant_id ON public.roles USING btree (tenant_id);


--
-- Name: idx_sso_states_expires_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_sso_states_expires_at ON public.sso_states USING btree (expires_at);


--
-- Name: idx_tenant_memberships_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_tenant_memberships_user_id ON public.tenant_memberships USING btree (user_id);


--
-- Name: idx_user_app_assignments_app_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_user_app_assignments_app_id ON public.user_app_assignments USING btree (app_id);


--
-- Name: idx_user_app_assignments_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_user_app_assignments_user_id ON public.user_app_assignments USING btree (user_id);


--
-- Name: idx_user_external_ids_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_user_external_ids_user_id ON public.user_external_ids USING btree (user_id);


--
-- Name: idx_user_org_memberships_org_unit_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_user_org_memberships_org_unit_id ON public.user_org_memberships USING btree (org_unit_id);


--
-- Name: idx_user_org_memberships_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_user_org_memberships_user_id ON public.user_org_memberships USING btree (user_id);


--
-- Name: idx_user_roles_role_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_user_roles_role_id ON public.user_roles USING btree (role_id);


--
-- Name: idx_user_roles_user_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_user_roles_user_id ON public.user_roles USING btree (user_id);


--
-- Name: uk_credentials_user_type; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_credentials_user_type ON public.credentials USING btree (user_id, type);


--
-- Name: uk_dingtalk_org_import_pc_pending; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_dingtalk_org_import_pc_pending ON public.dingtalk_org_import_pending_changes USING btree (org_unit_id, change_type, subject_key) WHERE ((status)::text = 'PENDING'::text);


--
-- Name: uk_dingtalk_org_sync_runs_single_running; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_dingtalk_org_sync_runs_single_running ON public.dingtalk_org_sync_runs USING btree ((1)) WHERE ((status)::text = 'RUNNING'::text);


--
-- Name: uk_federated_identities_provider_subject; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_federated_identities_provider_subject ON public.federated_identities USING btree (provider, subject);


--
-- Name: uk_org_units_ding_dept_id; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_org_units_ding_dept_id ON public.org_units USING btree (ding_dept_id) WHERE (ding_dept_id IS NOT NULL);


--
-- Name: uk_roles_tenant_app_code; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_roles_tenant_app_code ON public.roles USING btree (tenant_id, app_id, code) WHERE (app_id IS NOT NULL);


--
-- Name: uk_roles_tenant_code_tenant_wide; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_roles_tenant_code_tenant_wide ON public.roles USING btree (tenant_id, code) WHERE (app_id IS NULL);


--
-- Name: uk_user_external_ids_user_system; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_user_external_ids_user_system ON public.user_external_ids USING btree (user_id, tenant_id, system);


--
-- Name: uk_users_email; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_users_email ON public.users USING btree (email) WHERE (email IS NOT NULL);


--
-- Name: uk_users_username; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_users_username ON public.users USING btree (username) WHERE (username IS NOT NULL);


--
-- Name: admin_audit_logs admin_audit_logs_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.admin_audit_logs
    ADD CONSTRAINT admin_audit_logs_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: agent_api_keys agent_api_keys_agent_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agent_api_keys
    ADD CONSTRAINT agent_api_keys_agent_id_fkey FOREIGN KEY (agent_id) REFERENCES public.agents(id);


--
-- Name: agent_api_keys agent_api_keys_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agent_api_keys
    ADD CONSTRAINT agent_api_keys_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.users(id);


--
-- Name: agent_api_keys agent_api_keys_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agent_api_keys
    ADD CONSTRAINT agent_api_keys_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: agent_api_keys agent_api_keys_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agent_api_keys
    ADD CONSTRAINT agent_api_keys_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: agents agents_acting_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agents
    ADD CONSTRAINT agents_acting_user_id_fkey FOREIGN KEY (acting_user_id) REFERENCES public.users(id);


--
-- Name: agents agents_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agents
    ADD CONSTRAINT agents_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.users(id);


--
-- Name: agents agents_owner_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agents
    ADD CONSTRAINT agents_owner_user_id_fkey FOREIGN KEY (owner_user_id) REFERENCES public.users(id);


--
-- Name: agents agents_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.agents
    ADD CONSTRAINT agents_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: apps apps_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.apps
    ADD CONSTRAINT apps_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: audit_events audit_events_actor_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_events
    ADD CONSTRAINT audit_events_actor_user_id_fkey FOREIGN KEY (actor_user_id) REFERENCES public.users(id);


--
-- Name: audit_events audit_events_client_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_events
    ADD CONSTRAINT audit_events_client_id_fkey FOREIGN KEY (client_id) REFERENCES public.clients(id);


--
-- Name: audit_events audit_events_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_events
    ADD CONSTRAINT audit_events_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: authorization_codes authorization_codes_client_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.authorization_codes
    ADD CONSTRAINT authorization_codes_client_id_fkey FOREIGN KEY (client_id) REFERENCES public.clients(id);


--
-- Name: authorization_codes authorization_codes_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.authorization_codes
    ADD CONSTRAINT authorization_codes_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: authorization_codes authorization_codes_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.authorization_codes
    ADD CONSTRAINT authorization_codes_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: client_redirect_uris client_redirect_uris_client_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.client_redirect_uris
    ADD CONSTRAINT client_redirect_uris_client_id_fkey FOREIGN KEY (client_id) REFERENCES public.clients(id) ON DELETE CASCADE;


--
-- Name: client_scopes client_scopes_client_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.client_scopes
    ADD CONSTRAINT client_scopes_client_id_fkey FOREIGN KEY (client_id) REFERENCES public.clients(id) ON DELETE CASCADE;


--
-- Name: client_scopes client_scopes_permission_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.client_scopes
    ADD CONSTRAINT client_scopes_permission_id_fkey FOREIGN KEY (permission_id) REFERENCES public.permissions(id);


--
-- Name: clients clients_app_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.clients
    ADD CONSTRAINT clients_app_id_fkey FOREIGN KEY (app_id) REFERENCES public.apps(id);


--
-- Name: clients clients_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.clients
    ADD CONSTRAINT clients_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: credentials credentials_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.credentials
    ADD CONSTRAINT credentials_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: dingtalk_org_import_batches dingtalk_org_import_batches_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_import_batches
    ADD CONSTRAINT dingtalk_org_import_batches_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: dingtalk_org_import_members dingtalk_org_import_members_org_unit_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_import_members
    ADD CONSTRAINT dingtalk_org_import_members_org_unit_id_fkey FOREIGN KEY (org_unit_id) REFERENCES public.dingtalk_org_import_units(org_unit_id);


--
-- Name: dingtalk_org_import_pending_changes dingtalk_org_import_pending_changes_org_unit_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_import_pending_changes
    ADD CONSTRAINT dingtalk_org_import_pending_changes_org_unit_id_fkey FOREIGN KEY (org_unit_id) REFERENCES public.dingtalk_org_import_units(org_unit_id);


--
-- Name: dingtalk_org_import_units dingtalk_org_import_units_org_unit_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_import_units
    ADD CONSTRAINT dingtalk_org_import_units_org_unit_id_fkey FOREIGN KEY (org_unit_id) REFERENCES public.org_units(id);


--
-- Name: dingtalk_org_import_units dingtalk_org_import_units_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dingtalk_org_import_units
    ADD CONSTRAINT dingtalk_org_import_units_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: feature_api_bindings feature_api_bindings_api_permission_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feature_api_bindings
    ADD CONSTRAINT feature_api_bindings_api_permission_id_fkey FOREIGN KEY (api_permission_id) REFERENCES public.permissions(id) ON DELETE CASCADE;


--
-- Name: feature_api_bindings feature_api_bindings_source_permission_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feature_api_bindings
    ADD CONSTRAINT feature_api_bindings_source_permission_id_fkey FOREIGN KEY (source_permission_id) REFERENCES public.permissions(id) ON DELETE CASCADE;


--
-- Name: federated_identities federated_identities_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.federated_identities
    ADD CONSTRAINT federated_identities_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: org_units org_units_leader_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.org_units
    ADD CONSTRAINT org_units_leader_user_id_fkey FOREIGN KEY (leader_user_id) REFERENCES public.users(id);


--
-- Name: org_units org_units_parent_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.org_units
    ADD CONSTRAINT org_units_parent_id_fkey FOREIGN KEY (parent_id) REFERENCES public.org_units(id);


--
-- Name: org_units org_units_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.org_units
    ADD CONSTRAINT org_units_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: permission_group_items permission_group_items_group_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.permission_group_items
    ADD CONSTRAINT permission_group_items_group_id_fkey FOREIGN KEY (group_id) REFERENCES public.permission_groups(id) ON DELETE CASCADE;


--
-- Name: permission_group_items permission_group_items_permission_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.permission_group_items
    ADD CONSTRAINT permission_group_items_permission_id_fkey FOREIGN KEY (permission_id) REFERENCES public.permissions(id);


--
-- Name: refresh_tokens refresh_tokens_client_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refresh_tokens
    ADD CONSTRAINT refresh_tokens_client_id_fkey FOREIGN KEY (client_id) REFERENCES public.clients(id);


--
-- Name: refresh_tokens refresh_tokens_parent_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refresh_tokens
    ADD CONSTRAINT refresh_tokens_parent_id_fkey FOREIGN KEY (parent_id) REFERENCES public.refresh_tokens(id);


--
-- Name: refresh_tokens refresh_tokens_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refresh_tokens
    ADD CONSTRAINT refresh_tokens_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: refresh_tokens refresh_tokens_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refresh_tokens
    ADD CONSTRAINT refresh_tokens_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: role_permission_groups role_permission_groups_group_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permission_groups
    ADD CONSTRAINT role_permission_groups_group_id_fkey FOREIGN KEY (group_id) REFERENCES public.permission_groups(id);


--
-- Name: role_permission_groups role_permission_groups_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permission_groups
    ADD CONSTRAINT role_permission_groups_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.roles(id) ON DELETE CASCADE;


--
-- Name: role_permissions role_permissions_permission_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permissions
    ADD CONSTRAINT role_permissions_permission_id_fkey FOREIGN KEY (permission_id) REFERENCES public.permissions(id);


--
-- Name: role_permissions role_permissions_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permissions
    ADD CONSTRAINT role_permissions_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.roles(id) ON DELETE CASCADE;


--
-- Name: roles roles_app_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.roles
    ADD CONSTRAINT roles_app_id_fkey FOREIGN KEY (app_id) REFERENCES public.apps(id);


--
-- Name: roles roles_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.roles
    ADD CONSTRAINT roles_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.users(id) ON DELETE SET NULL;


--
-- Name: roles roles_includes_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.roles
    ADD CONSTRAINT roles_includes_role_id_fkey FOREIGN KEY (includes_role_id) REFERENCES public.roles(id);


--
-- Name: roles roles_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.roles
    ADD CONSTRAINT roles_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: tenant_memberships tenant_memberships_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tenant_memberships
    ADD CONSTRAINT tenant_memberships_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: tenant_memberships tenant_memberships_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tenant_memberships
    ADD CONSTRAINT tenant_memberships_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: user_app_assignments user_app_assignments_app_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_app_assignments
    ADD CONSTRAINT user_app_assignments_app_id_fkey FOREIGN KEY (app_id) REFERENCES public.apps(id);


--
-- Name: user_app_assignments user_app_assignments_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_app_assignments
    ADD CONSTRAINT user_app_assignments_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: user_app_assignments user_app_assignments_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_app_assignments
    ADD CONSTRAINT user_app_assignments_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: user_external_ids user_external_ids_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_external_ids
    ADD CONSTRAINT user_external_ids_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: user_external_ids user_external_ids_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_external_ids
    ADD CONSTRAINT user_external_ids_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: user_org_memberships user_org_memberships_org_unit_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_org_memberships
    ADD CONSTRAINT user_org_memberships_org_unit_id_fkey FOREIGN KEY (org_unit_id) REFERENCES public.org_units(id);


--
-- Name: user_org_memberships user_org_memberships_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_org_memberships
    ADD CONSTRAINT user_org_memberships_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: user_org_memberships user_org_memberships_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_org_memberships
    ADD CONSTRAINT user_org_memberships_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: user_roles user_roles_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_roles
    ADD CONSTRAINT user_roles_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.roles(id) ON DELETE CASCADE;


--
-- Name: user_roles user_roles_tenant_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_roles
    ADD CONSTRAINT user_roles_tenant_id_fkey FOREIGN KEY (tenant_id) REFERENCES public.tenants(id);


--
-- Name: user_roles user_roles_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_roles
    ADD CONSTRAINT user_roles_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- PostgreSQL database dump complete
--

-- Gateway scope catalog. App menus and buttons are created by each deployment.
INSERT INTO public.permissions (
    code, name, kind, description, app_code, gateway_audience,
    auto_grant_on_app_access, privileged_machine_only, risk_level)
VALUES
    ('ai.chat', 'AI chat', 'SCOPE', 'Gateway chat completion', NULL, 'ai', TRUE, FALSE, 'READ'),
    ('ai.workflow.invoke', 'AI workflow invoke', 'SCOPE', 'Privileged machine workflow invoke', NULL, 'ai', FALSE, TRUE, 'PRIVILEGED'),
    ('agent.demo.read', 'Demo agent read', 'SCOPE', 'Example MCP read scope for an app named demo', 'demo', 'mcp', TRUE, FALSE, 'READ'),
    ('agent.demo.propose', 'Demo agent propose', 'SCOPE', 'Example MCP propose scope. It does not write to another system.', 'demo', 'mcp', FALSE, FALSE, 'PROPOSE');
