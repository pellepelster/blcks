--
-- PostgreSQL database dump
--

\restrict BhvfUSToGzU7CDnSYl5vdJZddwDuJkDCKVaN1YTM3soHslMhNULdNlYGIirFKT1

-- Dumped from database version 18.4 (Debian 18.4-1.pgdg13+1)
-- Dumped by pg_dump version 18.4 (Debian 18.4-1.pgdg13+1)

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Data for Name: admin_event_entity; Type: TABLE DATA; Schema: public; Owner: keycloak
--

SET SESSION AUTHORIZATION DEFAULT;

ALTER TABLE public.admin_event_entity DISABLE TRIGGER ALL;

COPY public.admin_event_entity (id, admin_event_time, realm_id, operation_type, auth_realm_id, auth_client_id, auth_user_id, ip_address, resource_path, representation, error, resource_type, details_json) FROM stdin;
\.


ALTER TABLE public.admin_event_entity ENABLE TRIGGER ALL;

--
-- Data for Name: resource_server; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.resource_server DISABLE TRIGGER ALL;

COPY public.resource_server (id, allow_rs_remote_mgmt, policy_enforce_mode, decision_strategy) FROM stdin;
\.


ALTER TABLE public.resource_server ENABLE TRIGGER ALL;

--
-- Data for Name: resource_server_policy; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.resource_server_policy DISABLE TRIGGER ALL;

COPY public.resource_server_policy (id, name, description, type, decision_strategy, logic, resource_server_id, owner) FROM stdin;
\.


ALTER TABLE public.resource_server_policy ENABLE TRIGGER ALL;

--
-- Data for Name: associated_policy; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.associated_policy DISABLE TRIGGER ALL;

COPY public.associated_policy (policy_id, associated_policy_id) FROM stdin;
\.


ALTER TABLE public.associated_policy ENABLE TRIGGER ALL;

--
-- Data for Name: realm; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.realm DISABLE TRIGGER ALL;

COPY public.realm (id, access_code_lifespan, user_action_lifespan, access_token_lifespan, account_theme, admin_theme, email_theme, enabled, events_enabled, events_expiration, login_theme, name, not_before, password_policy, registration_allowed, remember_me, reset_password_allowed, social, ssl_required, sso_idle_timeout, sso_max_lifespan, update_profile_on_soc_login, verify_email, master_admin_client, login_lifespan, internationalization_enabled, default_locale, reg_email_as_username, admin_events_enabled, admin_events_details_enabled, edit_username_allowed, otp_policy_counter, otp_policy_window, otp_policy_period, otp_policy_digits, otp_policy_alg, otp_policy_type, browser_flow, registration_flow, direct_grant_flow, reset_credentials_flow, client_auth_flow, offline_session_idle_timeout, revoke_refresh_token, access_token_life_implicit, login_with_email_allowed, duplicate_emails_allowed, docker_auth_flow, refresh_token_max_reuse, allow_user_managed_access, sso_max_lifespan_remember_me, sso_idle_timeout_remember_me, default_role) FROM stdin;
blcks	60	300	300	\N	\N	blcks-keycloak	t	f	0	\N	blcks	0	\N	f	f	t	f	EXTERNAL	1800	36000	f	f	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	1800	f		f	f	f	f	0	1	30	6	HmacSHA1	totp	486208e5-3ae2-483d-bcd4-8386d85a36aa	9cc93caa-d5fe-473b-9b82-6ab08b874a03	b5e90f97-6505-4d43-8700-80fe53232346	10e6ff64-3c9c-41a2-80c9-74df8ba50c9c	ccdee914-dfcb-440f-a521-426b671d0a30	2592000	f	900	f	f	5806ade3-9d34-4fea-a741-36b5eab2b3b1	0	f	0	0	26524c76-16af-4d26-b6cc-ef6702a93faa
c98e4221-f981-4c44-9583-8ea686d3acbc	60	300	60	\N	\N	\N	t	f	0	\N	master	0	\N	f	f	f	f	EXTERNAL	1800	36000	f	f	a648e07c-648d-4524-a9aa-e137126e08f6	1800	f	\N	f	f	f	f	0	1	30	6	HmacSHA1	totp	d6d6b360-c886-41fd-bebc-74c84880d901	299c328c-ee00-4329-beda-ded7eb0d4a9f	d20577eb-d6c2-40a0-8cd3-fac2e2e0ddb8	c52bdb14-5cce-4050-97d5-5f0a18815dcc	6d1489d8-fd84-4ebc-a43e-e3ae0718d5ca	2592000	f	900	t	f	a59d807c-94d2-45b3-bb09-a532142000f0	0	f	0	0	504b5f1b-b8e4-40c6-a3dc-9f1bc0f187b3
\.


ALTER TABLE public.realm ENABLE TRIGGER ALL;

--
-- Data for Name: authentication_flow; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.authentication_flow DISABLE TRIGGER ALL;

COPY public.authentication_flow (id, alias, description, realm_id, provider_id, top_level, built_in) FROM stdin;
d6d6b360-c886-41fd-bebc-74c84880d901	browser	Browser based authentication	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	t	t
bb7b77cd-51d4-4ef3-b8bb-4d399f315fb9	forms	Username, password, otp and other auth forms.	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	f	t
d4611f95-e543-4053-8012-54c681a6bd65	Browser - Conditional 2FA	Flow to determine if any 2FA is required for the authentication	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	f	t
d20577eb-d6c2-40a0-8cd3-fac2e2e0ddb8	direct grant	OpenID Connect Resource Owner Grant	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	t	t
7bc0a4cf-aede-4d75-b4d1-c96b1d3d5f4f	Direct Grant - Conditional OTP	Flow to determine if the OTP is required for the authentication	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	f	t
299c328c-ee00-4329-beda-ded7eb0d4a9f	registration	Registration flow	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	t	t
4b35a0ec-1b7f-4a0b-b7b6-74d952ffca7e	registration form	Registration form	c98e4221-f981-4c44-9583-8ea686d3acbc	form-flow	f	t
c52bdb14-5cce-4050-97d5-5f0a18815dcc	reset credentials	Reset credentials for a user if they forgot their password or something	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	t	t
e795332c-d80c-4670-95ab-3b3b9768e871	Reset - Conditional OTP	Flow to determine if the OTP should be reset or not. Set to REQUIRED to force.	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	f	t
6d1489d8-fd84-4ebc-a43e-e3ae0718d5ca	clients	Base authentication for clients	c98e4221-f981-4c44-9583-8ea686d3acbc	client-flow	t	t
92770d02-ba1e-4767-8885-32a675d81474	first broker login	Actions taken after first broker login with identity provider account, which is not yet linked to any Keycloak account	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	t	t
87d1a006-eef9-41a5-818d-e65cb38e49f6	User creation or linking	Flow for the existing/non-existing user alternatives	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	f	t
730a6e19-a5ed-42dc-8a75-91c261e6f96e	Handle Existing Account	Handle what to do if there is existing account with same email/username like authenticated identity provider	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	f	t
29512a74-46f6-4c6e-aeb7-623fb6e79f3c	Account verification options	Method with which to verity the existing account	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	f	t
5a4b3883-6b7a-4741-aad1-7bb0feca5a4b	Verify Existing Account by Re-authentication	Reauthentication of existing account	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	f	t
45fe44da-db29-4055-8b41-63e0dc45c052	First broker login - Conditional 2FA	Flow to determine if any 2FA is required for the authentication	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	f	t
f8d0f0ab-b264-46c7-8b4a-a6906768c573	saml ecp	SAML ECP Profile Authentication Flow	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	t	t
a59d807c-94d2-45b3-bb09-a532142000f0	docker auth	Used by Docker clients to authenticate against the IDP	c98e4221-f981-4c44-9583-8ea686d3acbc	basic-flow	t	t
486208e5-3ae2-483d-bcd4-8386d85a36aa	browser	Browser based authentication	blcks	basic-flow	t	t
e3585eb5-1a8c-4e06-96da-36c1293252df	forms	Username, password, otp and other auth forms.	blcks	basic-flow	f	t
fa7ec670-54dd-40dc-aac3-9031ca1a2f26	Browser - Conditional 2FA	Flow to determine if any 2FA is required for the authentication	blcks	basic-flow	f	t
5ff63a08-f19e-4fa5-b8f7-d8121dc41f5e	Organization	\N	blcks	basic-flow	f	t
ff86f71d-5300-4c37-aa69-0407236929ce	Browser - Conditional Organization	Flow to determine if the organization identity-first login is to be used	blcks	basic-flow	f	t
b5e90f97-6505-4d43-8700-80fe53232346	direct grant	OpenID Connect Resource Owner Grant	blcks	basic-flow	t	t
5922d9dd-c57b-4651-9520-030b2d474274	Direct Grant - Conditional OTP	Flow to determine if the OTP is required for the authentication	blcks	basic-flow	f	t
9cc93caa-d5fe-473b-9b82-6ab08b874a03	registration	Registration flow	blcks	basic-flow	t	t
ff91abc9-1bf1-4dc6-a012-1161de9bb6a4	registration form	Registration form	blcks	form-flow	f	t
10e6ff64-3c9c-41a2-80c9-74df8ba50c9c	reset credentials	Reset credentials for a user if they forgot their password or something	blcks	basic-flow	t	t
a5ccb494-ecee-4e8b-bcd7-c96058b0e8b3	Reset - Conditional OTP	Flow to determine if the OTP should be reset or not. Set to REQUIRED to force.	blcks	basic-flow	f	t
ccdee914-dfcb-440f-a521-426b671d0a30	clients	Base authentication for clients	blcks	client-flow	t	t
c7704f7d-6e59-4cef-9812-2ac2ebb26d2e	first broker login	Actions taken after first broker login with identity provider account, which is not yet linked to any Keycloak account	blcks	basic-flow	t	t
7ce888d7-0ba0-4b2b-b405-d63052d132ea	User creation or linking	Flow for the existing/non-existing user alternatives	blcks	basic-flow	f	t
48b23c11-8ae9-406e-844a-7c3dc82d2606	Handle Existing Account	Handle what to do if there is existing account with same email/username like authenticated identity provider	blcks	basic-flow	f	t
8542f17c-9139-460a-8dcb-a05b6ee408f8	Account verification options	Method with which to verity the existing account	blcks	basic-flow	f	t
b0843bde-8486-4dd3-976c-fa26560db2aa	Verify Existing Account by Re-authentication	Reauthentication of existing account	blcks	basic-flow	f	t
16e946e0-04c4-40ac-b808-64a6e74d1d84	First broker login - Conditional 2FA	Flow to determine if any 2FA is required for the authentication	blcks	basic-flow	f	t
838d575d-e35a-47a0-aee5-baffbe891e4c	First Broker Login - Conditional Organization	Flow to determine if the authenticator that adds organization members is to be used	blcks	basic-flow	f	t
90b10e24-9033-4af4-a656-9bbf18a76d0f	saml ecp	SAML ECP Profile Authentication Flow	blcks	basic-flow	t	t
5806ade3-9d34-4fea-a741-36b5eab2b3b1	docker auth	Used by Docker clients to authenticate against the IDP	blcks	basic-flow	t	t
\.


ALTER TABLE public.authentication_flow ENABLE TRIGGER ALL;

--
-- Data for Name: authentication_execution; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.authentication_execution DISABLE TRIGGER ALL;

COPY public.authentication_execution (id, alias, authenticator, realm_id, flow_id, requirement, priority, authenticator_flow, auth_flow_id, auth_config) FROM stdin;
5729ff64-e21f-431e-93ee-2891b066ad58	\N	auth-cookie	c98e4221-f981-4c44-9583-8ea686d3acbc	d6d6b360-c886-41fd-bebc-74c84880d901	2	10	f	\N	\N
6267df48-c5a7-468e-982e-a2883ab404bc	\N	auth-spnego	c98e4221-f981-4c44-9583-8ea686d3acbc	d6d6b360-c886-41fd-bebc-74c84880d901	3	20	f	\N	\N
ee7fbc13-f2fc-459f-b323-57515c1e7b38	\N	identity-provider-redirector	c98e4221-f981-4c44-9583-8ea686d3acbc	d6d6b360-c886-41fd-bebc-74c84880d901	2	25	f	\N	\N
e4962322-4e0a-457d-9552-63da6f03a8f6	\N	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	d6d6b360-c886-41fd-bebc-74c84880d901	2	30	t	bb7b77cd-51d4-4ef3-b8bb-4d399f315fb9	\N
834d1e78-b589-42db-827c-a21ef897edb1	\N	auth-username-password-form	c98e4221-f981-4c44-9583-8ea686d3acbc	bb7b77cd-51d4-4ef3-b8bb-4d399f315fb9	0	10	f	\N	\N
d2a42aad-4791-4366-99ea-d41383b2bbf3	\N	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	bb7b77cd-51d4-4ef3-b8bb-4d399f315fb9	1	20	t	d4611f95-e543-4053-8012-54c681a6bd65	\N
ee395b3d-2b95-47f0-b35f-6a9c006ed888	\N	conditional-user-configured	c98e4221-f981-4c44-9583-8ea686d3acbc	d4611f95-e543-4053-8012-54c681a6bd65	0	10	f	\N	\N
275818ac-d154-4eb7-83cb-e09d0b7bfe72	\N	conditional-credential	c98e4221-f981-4c44-9583-8ea686d3acbc	d4611f95-e543-4053-8012-54c681a6bd65	0	20	f	\N	4caeb633-bee4-48e0-b4c8-48e3025c09a7
6df91465-0e41-47bf-9b37-42bf73273bd5	\N	auth-otp-form	c98e4221-f981-4c44-9583-8ea686d3acbc	d4611f95-e543-4053-8012-54c681a6bd65	2	30	f	\N	\N
c2922746-bcc2-4f7d-aa8f-48a0ed15df86	\N	webauthn-authenticator	c98e4221-f981-4c44-9583-8ea686d3acbc	d4611f95-e543-4053-8012-54c681a6bd65	3	40	f	\N	\N
ea5957aa-fc48-42d1-8bff-26d0e667e37d	\N	auth-recovery-authn-code-form	c98e4221-f981-4c44-9583-8ea686d3acbc	d4611f95-e543-4053-8012-54c681a6bd65	3	50	f	\N	\N
af1396a1-1baf-443c-9dd1-733f4dd0fdba	\N	direct-grant-validate-username	c98e4221-f981-4c44-9583-8ea686d3acbc	d20577eb-d6c2-40a0-8cd3-fac2e2e0ddb8	0	10	f	\N	\N
757dd930-70bd-4503-b437-e9e4b9242ea3	\N	direct-grant-validate-password	c98e4221-f981-4c44-9583-8ea686d3acbc	d20577eb-d6c2-40a0-8cd3-fac2e2e0ddb8	0	20	f	\N	\N
eae95da0-eae8-4095-90b0-96ee2bb45998	\N	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	d20577eb-d6c2-40a0-8cd3-fac2e2e0ddb8	1	30	t	7bc0a4cf-aede-4d75-b4d1-c96b1d3d5f4f	\N
9a5410f2-5f24-409d-9979-ba8d47bcbd47	\N	conditional-user-configured	c98e4221-f981-4c44-9583-8ea686d3acbc	7bc0a4cf-aede-4d75-b4d1-c96b1d3d5f4f	0	10	f	\N	\N
daf642a2-44b6-4d16-87a8-de95c19c09c1	\N	direct-grant-validate-otp	c98e4221-f981-4c44-9583-8ea686d3acbc	7bc0a4cf-aede-4d75-b4d1-c96b1d3d5f4f	0	20	f	\N	\N
1fd93e0b-460a-4710-87bb-50241db1e268	\N	registration-page-form	c98e4221-f981-4c44-9583-8ea686d3acbc	299c328c-ee00-4329-beda-ded7eb0d4a9f	0	10	t	4b35a0ec-1b7f-4a0b-b7b6-74d952ffca7e	\N
95366924-aa82-4a9a-809f-be3822edbff6	\N	registration-user-creation	c98e4221-f981-4c44-9583-8ea686d3acbc	4b35a0ec-1b7f-4a0b-b7b6-74d952ffca7e	0	20	f	\N	\N
595204f8-789b-4d07-8c7c-4da62eacbc3c	\N	registration-password-action	c98e4221-f981-4c44-9583-8ea686d3acbc	4b35a0ec-1b7f-4a0b-b7b6-74d952ffca7e	0	50	f	\N	\N
5a7bdc78-07f5-4aac-84eb-1d6d1da011fd	\N	registration-recaptcha-action	c98e4221-f981-4c44-9583-8ea686d3acbc	4b35a0ec-1b7f-4a0b-b7b6-74d952ffca7e	3	60	f	\N	\N
d3cfab84-1f59-4730-9e25-005decfe845c	\N	registration-terms-and-conditions	c98e4221-f981-4c44-9583-8ea686d3acbc	4b35a0ec-1b7f-4a0b-b7b6-74d952ffca7e	3	70	f	\N	\N
857a237e-7336-4aac-80f9-0f79a996370e	\N	reset-credentials-choose-user	c98e4221-f981-4c44-9583-8ea686d3acbc	c52bdb14-5cce-4050-97d5-5f0a18815dcc	0	10	f	\N	\N
8ca77413-75f1-4142-b019-37310d7cba9d	\N	reset-credential-email	c98e4221-f981-4c44-9583-8ea686d3acbc	c52bdb14-5cce-4050-97d5-5f0a18815dcc	0	20	f	\N	\N
403bd26b-718a-4ceb-ae2f-3002cf026904	\N	reset-password	c98e4221-f981-4c44-9583-8ea686d3acbc	c52bdb14-5cce-4050-97d5-5f0a18815dcc	0	30	f	\N	\N
f606abbf-0e53-497a-b7d4-dbaa9a252a38	\N	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	c52bdb14-5cce-4050-97d5-5f0a18815dcc	1	40	t	e795332c-d80c-4670-95ab-3b3b9768e871	\N
e01cafdd-d765-42b9-b104-ca48c9529237	\N	conditional-user-configured	c98e4221-f981-4c44-9583-8ea686d3acbc	e795332c-d80c-4670-95ab-3b3b9768e871	0	10	f	\N	\N
1eebc255-5750-4b91-8287-49305c91ee8d	\N	reset-otp	c98e4221-f981-4c44-9583-8ea686d3acbc	e795332c-d80c-4670-95ab-3b3b9768e871	0	20	f	\N	\N
9942bef0-4e85-4749-b414-55ffbc93c227	\N	client-secret	c98e4221-f981-4c44-9583-8ea686d3acbc	6d1489d8-fd84-4ebc-a43e-e3ae0718d5ca	2	10	f	\N	\N
33e517c7-3b9a-4716-a131-c081733b06f5	\N	client-jwt	c98e4221-f981-4c44-9583-8ea686d3acbc	6d1489d8-fd84-4ebc-a43e-e3ae0718d5ca	2	20	f	\N	\N
b47d6a7c-36af-4427-9170-e2d77a810995	\N	client-secret-jwt	c98e4221-f981-4c44-9583-8ea686d3acbc	6d1489d8-fd84-4ebc-a43e-e3ae0718d5ca	2	30	f	\N	\N
e2368d79-6758-43be-9731-ebd79c1d322e	\N	client-x509	c98e4221-f981-4c44-9583-8ea686d3acbc	6d1489d8-fd84-4ebc-a43e-e3ae0718d5ca	2	40	f	\N	\N
1d0bfd46-c53d-466e-8560-441d7a3a8a91	\N	idp-review-profile	c98e4221-f981-4c44-9583-8ea686d3acbc	92770d02-ba1e-4767-8885-32a675d81474	0	10	f	\N	e3720136-2a68-4a00-ad81-629704bade4a
a7d8652c-e783-4157-af8a-e68804b247e3	\N	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	92770d02-ba1e-4767-8885-32a675d81474	0	20	t	87d1a006-eef9-41a5-818d-e65cb38e49f6	\N
837a9d14-5557-4ed6-821f-e9d391e62e9b	\N	idp-create-user-if-unique	c98e4221-f981-4c44-9583-8ea686d3acbc	87d1a006-eef9-41a5-818d-e65cb38e49f6	2	10	f	\N	1470adfe-926a-486b-9e9f-8dc37e553a27
41082408-5944-4324-8f50-50883c05f1e4	\N	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	87d1a006-eef9-41a5-818d-e65cb38e49f6	2	20	t	730a6e19-a5ed-42dc-8a75-91c261e6f96e	\N
7951c3e9-b155-4af2-8642-4b10c929bb88	\N	idp-confirm-link	c98e4221-f981-4c44-9583-8ea686d3acbc	730a6e19-a5ed-42dc-8a75-91c261e6f96e	0	10	f	\N	\N
f2d214a9-e657-468d-b123-37681c436e9c	\N	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	730a6e19-a5ed-42dc-8a75-91c261e6f96e	0	20	t	29512a74-46f6-4c6e-aeb7-623fb6e79f3c	\N
c1602ec6-dac5-4bc9-b58d-fc9bd7509fa3	\N	idp-email-verification	c98e4221-f981-4c44-9583-8ea686d3acbc	29512a74-46f6-4c6e-aeb7-623fb6e79f3c	2	10	f	\N	\N
edec1b84-4931-4ccf-a638-ce9b1d8e3ea8	\N	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	29512a74-46f6-4c6e-aeb7-623fb6e79f3c	2	20	t	5a4b3883-6b7a-4741-aad1-7bb0feca5a4b	\N
70a395ac-9055-4da7-943b-5d3528f8dd48	\N	idp-username-password-form	c98e4221-f981-4c44-9583-8ea686d3acbc	5a4b3883-6b7a-4741-aad1-7bb0feca5a4b	0	10	f	\N	\N
a4713d45-1a70-4e23-94af-8caadb187586	\N	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	5a4b3883-6b7a-4741-aad1-7bb0feca5a4b	1	20	t	45fe44da-db29-4055-8b41-63e0dc45c052	\N
d936acbb-414b-4c8c-ab44-5702e75caf39	\N	conditional-user-configured	c98e4221-f981-4c44-9583-8ea686d3acbc	45fe44da-db29-4055-8b41-63e0dc45c052	0	10	f	\N	\N
b8cd618e-516b-4ac1-af31-9a315c758f98	\N	conditional-credential	c98e4221-f981-4c44-9583-8ea686d3acbc	45fe44da-db29-4055-8b41-63e0dc45c052	0	20	f	\N	55ff90d3-eb0f-4fd8-84d2-f679013af484
b6def945-d7b7-4eb3-bf11-8d7f3d02f93f	\N	auth-otp-form	c98e4221-f981-4c44-9583-8ea686d3acbc	45fe44da-db29-4055-8b41-63e0dc45c052	2	30	f	\N	\N
2061751b-6c66-41aa-97f4-c569ccc85c2c	\N	webauthn-authenticator	c98e4221-f981-4c44-9583-8ea686d3acbc	45fe44da-db29-4055-8b41-63e0dc45c052	3	40	f	\N	\N
bd1da439-a009-4345-822f-b5a07203f29a	\N	auth-recovery-authn-code-form	c98e4221-f981-4c44-9583-8ea686d3acbc	45fe44da-db29-4055-8b41-63e0dc45c052	3	50	f	\N	\N
e340e52b-bd9a-444a-9f62-933e1d18851e	\N	http-basic-authenticator	c98e4221-f981-4c44-9583-8ea686d3acbc	f8d0f0ab-b264-46c7-8b4a-a6906768c573	0	10	f	\N	\N
007f6d22-97a0-4d7d-875b-bcaf2a2e7dcb	\N	docker-http-basic-authenticator	c98e4221-f981-4c44-9583-8ea686d3acbc	a59d807c-94d2-45b3-bb09-a532142000f0	0	10	f	\N	\N
3f17c0ce-1aee-4730-a6ad-580717fba14b	\N	auth-cookie	blcks	486208e5-3ae2-483d-bcd4-8386d85a36aa	2	10	f	\N	\N
c6a8af18-9589-4d1b-b32e-f84e9cb1f5f3	\N	auth-spnego	blcks	486208e5-3ae2-483d-bcd4-8386d85a36aa	3	20	f	\N	\N
0ba5a6d5-a50d-4d75-8a8e-49043b742646	\N	identity-provider-redirector	blcks	486208e5-3ae2-483d-bcd4-8386d85a36aa	2	25	f	\N	\N
7f5a6aa9-9df7-4e86-907a-c72782cfa392	\N	\N	blcks	486208e5-3ae2-483d-bcd4-8386d85a36aa	2	30	t	e3585eb5-1a8c-4e06-96da-36c1293252df	\N
253579e6-eed1-495b-bec9-f1ae4d6f2a50	\N	auth-username-password-form	blcks	e3585eb5-1a8c-4e06-96da-36c1293252df	0	10	f	\N	\N
0505c4c5-c524-46bd-9f3f-ecb22d036ca4	\N	\N	blcks	e3585eb5-1a8c-4e06-96da-36c1293252df	1	20	t	fa7ec670-54dd-40dc-aac3-9031ca1a2f26	\N
83c00200-c200-431a-9dd0-baa670a6f976	\N	conditional-user-configured	blcks	fa7ec670-54dd-40dc-aac3-9031ca1a2f26	0	10	f	\N	\N
d9a7f54d-8a6e-46f2-9faa-ea2d2391bdff	\N	conditional-credential	blcks	fa7ec670-54dd-40dc-aac3-9031ca1a2f26	0	20	f	\N	2e356111-2c59-4447-b171-6f06d65bfe10
31fc571a-41d0-4714-842e-811119c4ef90	\N	auth-otp-form	blcks	fa7ec670-54dd-40dc-aac3-9031ca1a2f26	2	30	f	\N	\N
50468a9b-76ad-4140-b3eb-5d2d1e86273b	\N	webauthn-authenticator	blcks	fa7ec670-54dd-40dc-aac3-9031ca1a2f26	3	40	f	\N	\N
f0629ba9-5a51-4e97-9c76-39efb4e7dc96	\N	auth-recovery-authn-code-form	blcks	fa7ec670-54dd-40dc-aac3-9031ca1a2f26	3	50	f	\N	\N
276192ed-1a83-417b-8d09-1dd67023f1e1	\N	\N	blcks	486208e5-3ae2-483d-bcd4-8386d85a36aa	2	26	t	5ff63a08-f19e-4fa5-b8f7-d8121dc41f5e	\N
d441d542-806d-4173-be75-0c0696bc41af	\N	\N	blcks	5ff63a08-f19e-4fa5-b8f7-d8121dc41f5e	1	10	t	ff86f71d-5300-4c37-aa69-0407236929ce	\N
f457ddc3-2672-4533-9e08-ba14661d4740	\N	conditional-user-configured	blcks	ff86f71d-5300-4c37-aa69-0407236929ce	0	10	f	\N	\N
9009c9a1-0aac-488a-a2a0-65e0447f1f39	\N	organization	blcks	ff86f71d-5300-4c37-aa69-0407236929ce	2	20	f	\N	\N
1a425953-2039-4ba6-8d7d-aba16efe0fe2	\N	direct-grant-validate-username	blcks	b5e90f97-6505-4d43-8700-80fe53232346	0	10	f	\N	\N
b1f893d4-2a05-432b-b8b2-64e0f129a5c6	\N	direct-grant-validate-password	blcks	b5e90f97-6505-4d43-8700-80fe53232346	0	20	f	\N	\N
67cd54ea-dc29-415a-b075-84322820f40d	\N	\N	blcks	b5e90f97-6505-4d43-8700-80fe53232346	1	30	t	5922d9dd-c57b-4651-9520-030b2d474274	\N
aab675b6-289a-4fad-96ab-5beb097026be	\N	conditional-user-configured	blcks	5922d9dd-c57b-4651-9520-030b2d474274	0	10	f	\N	\N
43b9a0d4-d4de-4e2e-b54e-ae31df9d3330	\N	direct-grant-validate-otp	blcks	5922d9dd-c57b-4651-9520-030b2d474274	0	20	f	\N	\N
37b02a37-9afc-4dc6-92bd-5fa3abfdc708	\N	registration-page-form	blcks	9cc93caa-d5fe-473b-9b82-6ab08b874a03	0	10	t	ff91abc9-1bf1-4dc6-a012-1161de9bb6a4	\N
f4043dfc-4ad1-4619-8ccd-303d8ee3eac2	\N	registration-user-creation	blcks	ff91abc9-1bf1-4dc6-a012-1161de9bb6a4	0	20	f	\N	\N
b1d26e1e-1e75-4ed0-ac6b-624e8940dd2d	\N	registration-password-action	blcks	ff91abc9-1bf1-4dc6-a012-1161de9bb6a4	0	50	f	\N	\N
92a9210c-1f3e-437c-bfe3-5f0bbd87cbed	\N	registration-recaptcha-action	blcks	ff91abc9-1bf1-4dc6-a012-1161de9bb6a4	3	60	f	\N	\N
81bfb4c2-5376-4bdb-a646-cc742b59169a	\N	registration-terms-and-conditions	blcks	ff91abc9-1bf1-4dc6-a012-1161de9bb6a4	3	70	f	\N	\N
98e88a40-694b-454f-86da-444060f3b7fd	\N	reset-credentials-choose-user	blcks	10e6ff64-3c9c-41a2-80c9-74df8ba50c9c	0	10	f	\N	\N
27690e4f-7db6-45b2-b044-ae7ef198d4af	\N	reset-credential-email	blcks	10e6ff64-3c9c-41a2-80c9-74df8ba50c9c	0	20	f	\N	\N
a99405a2-b027-4e0a-b2a8-1ad2d5b63bb2	\N	reset-password	blcks	10e6ff64-3c9c-41a2-80c9-74df8ba50c9c	0	30	f	\N	\N
250d78f1-bacf-46f6-aaa2-e01d9393e989	\N	\N	blcks	10e6ff64-3c9c-41a2-80c9-74df8ba50c9c	1	40	t	a5ccb494-ecee-4e8b-bcd7-c96058b0e8b3	\N
ca649cdf-1c7b-4fb2-9411-423c17d4d779	\N	conditional-user-configured	blcks	a5ccb494-ecee-4e8b-bcd7-c96058b0e8b3	0	10	f	\N	\N
43671fc0-2e82-4f76-8990-d6362bb15e63	\N	reset-otp	blcks	a5ccb494-ecee-4e8b-bcd7-c96058b0e8b3	0	20	f	\N	\N
0df308a3-ff8c-47df-8e18-6858c9c6d9a3	\N	client-secret	blcks	ccdee914-dfcb-440f-a521-426b671d0a30	2	10	f	\N	\N
e6141cb6-2468-4665-9eb1-3f8f74ca676c	\N	client-jwt	blcks	ccdee914-dfcb-440f-a521-426b671d0a30	2	20	f	\N	\N
43f9ad54-6f6c-49fb-9c1a-016760227a41	\N	client-secret-jwt	blcks	ccdee914-dfcb-440f-a521-426b671d0a30	2	30	f	\N	\N
c9f02763-3ef7-4f34-8a90-c60cf799af26	\N	client-x509	blcks	ccdee914-dfcb-440f-a521-426b671d0a30	2	40	f	\N	\N
035cd3f4-dc9f-492e-a0ca-cdf9ee85cb59	\N	idp-review-profile	blcks	c7704f7d-6e59-4cef-9812-2ac2ebb26d2e	0	10	f	\N	a0db3130-d29c-4e09-92da-c5188df007f9
05089798-277a-4efa-a98b-2af61129a420	\N	\N	blcks	c7704f7d-6e59-4cef-9812-2ac2ebb26d2e	0	20	t	7ce888d7-0ba0-4b2b-b405-d63052d132ea	\N
fda10895-8da3-49ff-acae-28e5027bb99e	\N	idp-create-user-if-unique	blcks	7ce888d7-0ba0-4b2b-b405-d63052d132ea	2	10	f	\N	010bf695-e69f-4dcd-810e-209c095558cf
83659bb1-029e-4d6b-9edb-7247ccbabcf0	\N	\N	blcks	7ce888d7-0ba0-4b2b-b405-d63052d132ea	2	20	t	48b23c11-8ae9-406e-844a-7c3dc82d2606	\N
56a762a9-edbc-4e2a-9f9e-619619e9b78c	\N	idp-confirm-link	blcks	48b23c11-8ae9-406e-844a-7c3dc82d2606	0	10	f	\N	\N
fd5469f2-39f9-4f50-ba52-b2100eba2684	\N	\N	blcks	48b23c11-8ae9-406e-844a-7c3dc82d2606	0	20	t	8542f17c-9139-460a-8dcb-a05b6ee408f8	\N
8faffbe2-a6bd-4fad-be0d-114b348a73e9	\N	idp-email-verification	blcks	8542f17c-9139-460a-8dcb-a05b6ee408f8	2	10	f	\N	\N
74e3ef56-2868-4d15-ab28-74d22f8c0626	\N	\N	blcks	8542f17c-9139-460a-8dcb-a05b6ee408f8	2	20	t	b0843bde-8486-4dd3-976c-fa26560db2aa	\N
7df1b0c2-ae94-4dcb-8ab8-66d34a35cac8	\N	idp-username-password-form	blcks	b0843bde-8486-4dd3-976c-fa26560db2aa	0	10	f	\N	\N
ced96f09-90d4-49ce-8418-453dd63c1150	\N	\N	blcks	b0843bde-8486-4dd3-976c-fa26560db2aa	1	20	t	16e946e0-04c4-40ac-b808-64a6e74d1d84	\N
b1df52d5-82af-4a51-84ef-1fd4d46933d4	\N	conditional-user-configured	blcks	16e946e0-04c4-40ac-b808-64a6e74d1d84	0	10	f	\N	\N
83511455-675d-4203-a515-a9646420bfe1	\N	conditional-credential	blcks	16e946e0-04c4-40ac-b808-64a6e74d1d84	0	20	f	\N	27af2301-21fb-4195-b62c-cefa1be5c980
1dd54721-3bb7-4187-9166-025b7a6d557b	\N	auth-otp-form	blcks	16e946e0-04c4-40ac-b808-64a6e74d1d84	2	30	f	\N	\N
1b3f9b4f-8b4d-4401-bae4-4d39d0827e0b	\N	webauthn-authenticator	blcks	16e946e0-04c4-40ac-b808-64a6e74d1d84	3	40	f	\N	\N
44897aa9-0158-40ac-969d-5471198cc98d	\N	auth-recovery-authn-code-form	blcks	16e946e0-04c4-40ac-b808-64a6e74d1d84	3	50	f	\N	\N
ad1334d9-9dc1-405a-a5b7-f3f93860d434	\N	\N	blcks	c7704f7d-6e59-4cef-9812-2ac2ebb26d2e	1	60	t	838d575d-e35a-47a0-aee5-baffbe891e4c	\N
7e071b48-879c-409b-b248-0d0229e20974	\N	conditional-user-configured	blcks	838d575d-e35a-47a0-aee5-baffbe891e4c	0	10	f	\N	\N
a34b5c44-5d7a-4052-9d8a-f82ad412c53c	\N	idp-add-organization-member	blcks	838d575d-e35a-47a0-aee5-baffbe891e4c	0	20	f	\N	\N
b3af9c13-8a7d-4370-8f57-019d170c849e	\N	http-basic-authenticator	blcks	90b10e24-9033-4af4-a656-9bbf18a76d0f	0	10	f	\N	\N
4c687e39-e765-4bcc-8f2d-fea3ced65657	\N	docker-http-basic-authenticator	blcks	5806ade3-9d34-4fea-a741-36b5eab2b3b1	0	10	f	\N	\N
\.


ALTER TABLE public.authentication_execution ENABLE TRIGGER ALL;

--
-- Data for Name: authenticator_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.authenticator_config DISABLE TRIGGER ALL;

COPY public.authenticator_config (id, alias, realm_id) FROM stdin;
4caeb633-bee4-48e0-b4c8-48e3025c09a7	browser-conditional-credential	c98e4221-f981-4c44-9583-8ea686d3acbc
e3720136-2a68-4a00-ad81-629704bade4a	review profile config	c98e4221-f981-4c44-9583-8ea686d3acbc
1470adfe-926a-486b-9e9f-8dc37e553a27	create unique user config	c98e4221-f981-4c44-9583-8ea686d3acbc
55ff90d3-eb0f-4fd8-84d2-f679013af484	first-broker-login-conditional-credential	c98e4221-f981-4c44-9583-8ea686d3acbc
2e356111-2c59-4447-b171-6f06d65bfe10	browser-conditional-credential	blcks
a0db3130-d29c-4e09-92da-c5188df007f9	review profile config	blcks
010bf695-e69f-4dcd-810e-209c095558cf	create unique user config	blcks
27af2301-21fb-4195-b62c-cefa1be5c980	first-broker-login-conditional-credential	blcks
\.


ALTER TABLE public.authenticator_config ENABLE TRIGGER ALL;

--
-- Data for Name: authenticator_config_entry; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.authenticator_config_entry DISABLE TRIGGER ALL;

COPY public.authenticator_config_entry (authenticator_id, value, name) FROM stdin;
1470adfe-926a-486b-9e9f-8dc37e553a27	false	require.password.update.after.registration
4caeb633-bee4-48e0-b4c8-48e3025c09a7	webauthn-passwordless	credentials
55ff90d3-eb0f-4fd8-84d2-f679013af484	webauthn-passwordless	credentials
e3720136-2a68-4a00-ad81-629704bade4a	missing	update.profile.on.first.login
010bf695-e69f-4dcd-810e-209c095558cf	false	require.password.update.after.registration
27af2301-21fb-4195-b62c-cefa1be5c980	webauthn-passwordless	credentials
2e356111-2c59-4447-b171-6f06d65bfe10	webauthn-passwordless	credentials
a0db3130-d29c-4e09-92da-c5188df007f9	missing	update.profile.on.first.login
\.


ALTER TABLE public.authenticator_config_entry ENABLE TRIGGER ALL;

--
-- Data for Name: broker_link; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.broker_link DISABLE TRIGGER ALL;

COPY public.broker_link (identity_provider, storage_provider_id, realm_id, broker_user_id, broker_username, token, user_id) FROM stdin;
\.


ALTER TABLE public.broker_link ENABLE TRIGGER ALL;

--
-- Data for Name: client; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.client DISABLE TRIGGER ALL;

COPY public.client (id, enabled, full_scope_allowed, client_id, not_before, public_client, secret, base_url, bearer_only, management_url, surrogate_auth_required, realm_id, protocol, node_rereg_timeout, frontchannel_logout, consent_required, name, service_accounts_enabled, client_authenticator_type, root_url, description, registration_token, standard_flow_enabled, implicit_flow_enabled, direct_access_grants_enabled, always_display_in_console) FROM stdin;
a648e07c-648d-4524-a9aa-e137126e08f6	t	f	master-realm	0	f	\N	\N	t	\N	f	c98e4221-f981-4c44-9583-8ea686d3acbc	\N	0	f	f	master Realm	f	client-secret	\N	\N	\N	t	f	f	f
eb6d8340-1a51-4421-84a5-da93d0df6a38	t	f	account	0	t	\N	/realms/master/account/	f	\N	f	c98e4221-f981-4c44-9583-8ea686d3acbc	openid-connect	0	f	f	${client_account}	f	client-secret	${authBaseUrl}	\N	\N	t	f	f	f
787040eb-71ba-485d-9a40-f942f6761baf	t	f	account-console	0	t	\N	/realms/master/account/	f	\N	f	c98e4221-f981-4c44-9583-8ea686d3acbc	openid-connect	0	f	f	${client_account-console}	f	client-secret	${authBaseUrl}	\N	\N	t	f	f	f
edd1ce3b-1769-411f-9c34-7c6a35793bc0	t	f	broker	0	f	\N	\N	t	\N	f	c98e4221-f981-4c44-9583-8ea686d3acbc	openid-connect	0	f	f	${client_broker}	f	client-secret	\N	\N	\N	t	f	f	f
8205c0a6-60b1-41fe-acec-1c1ba5098159	t	t	security-admin-console	0	t	\N	/admin/master/console/	f	\N	f	c98e4221-f981-4c44-9583-8ea686d3acbc	openid-connect	0	f	f	${client_security-admin-console}	f	client-secret	${authAdminUrl}	\N	\N	t	f	f	f
7ad3f84e-795d-4659-84d1-3756ae45610b	t	t	admin-cli	0	t	\N	\N	f	\N	f	c98e4221-f981-4c44-9583-8ea686d3acbc	openid-connect	0	f	f	${client_admin-cli}	f	client-secret	\N	\N	\N	f	f	t	f
00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	f	blcks-realm	0	f	\N	\N	t	\N	f	c98e4221-f981-4c44-9583-8ea686d3acbc	\N	0	f	f	blcks Realm	f	client-secret	\N	\N	\N	t	f	f	f
85e9f191-0d60-4ab2-9721-f499ba891837	t	f	realm-management	0	f	\N	\N	t	\N	f	blcks	openid-connect	0	f	f	${client_realm-management}	f	client-secret	\N	\N	\N	t	f	f	f
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	t	f	account	0	t	\N	/realms/blcks/account/	f	\N	f	blcks	openid-connect	0	f	f	${client_account}	f	client-secret	${authBaseUrl}	\N	\N	t	f	f	f
cb62a428-ef52-427a-9325-a6c36eb4a101	t	f	account-console	0	t	\N	/realms/blcks/account/	f	\N	f	blcks	openid-connect	0	f	f	${client_account-console}	f	client-secret	${authBaseUrl}	\N	\N	t	f	f	f
44ff86ca-1374-48aa-833a-d251ba246e37	t	f	broker	0	f	\N	\N	t	\N	f	blcks	openid-connect	0	f	f	${client_broker}	f	client-secret	\N	\N	\N	t	f	f	f
dfff55ee-f6dd-41a1-ad67-62249befee37	t	t	security-admin-console	0	t	\N	/admin/blcks/console/	f	\N	f	blcks	openid-connect	0	f	f	${client_security-admin-console}	f	client-secret	${authAdminUrl}	\N	\N	t	f	f	f
152c6090-0e56-4c0b-9b19-fb3418feb502	t	t	admin-cli	0	t	\N	\N	f	\N	f	blcks	openid-connect	0	f	f	${client_admin-cli}	f	client-secret	\N	\N	\N	f	f	t	f
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	t	t	blcks-cli	0	t	\N		f		f	blcks	openid-connect	-1	f	f	blcks cli	f	client-secret	\N		\N	f	f	f	f
6793fcc4-2de6-4a58-962e-37fff70550af	t	t	blcks-frontend	0	t	\N		f		f	blcks	openid-connect	-1	f	f	blcks frontend	f	client-secret	\N		\N	t	f	f	f
\.


ALTER TABLE public.client ENABLE TRIGGER ALL;

--
-- Data for Name: client_attributes; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.client_attributes DISABLE TRIGGER ALL;

COPY public.client_attributes (client_id, name, value) FROM stdin;
eb6d8340-1a51-4421-84a5-da93d0df6a38	post.logout.redirect.uris	+
787040eb-71ba-485d-9a40-f942f6761baf	post.logout.redirect.uris	+
787040eb-71ba-485d-9a40-f942f6761baf	pkce.code.challenge.method	S256
8205c0a6-60b1-41fe-acec-1c1ba5098159	post.logout.redirect.uris	+
8205c0a6-60b1-41fe-acec-1c1ba5098159	pkce.code.challenge.method	S256
8205c0a6-60b1-41fe-acec-1c1ba5098159	client.use.lightweight.access.token.enabled	true
7ad3f84e-795d-4659-84d1-3756ae45610b	client.use.lightweight.access.token.enabled	true
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	post.logout.redirect.uris	+
cb62a428-ef52-427a-9325-a6c36eb4a101	post.logout.redirect.uris	+
cb62a428-ef52-427a-9325-a6c36eb4a101	pkce.code.challenge.method	S256
dfff55ee-f6dd-41a1-ad67-62249befee37	post.logout.redirect.uris	+
dfff55ee-f6dd-41a1-ad67-62249befee37	pkce.code.challenge.method	S256
dfff55ee-f6dd-41a1-ad67-62249befee37	client.use.lightweight.access.token.enabled	true
152c6090-0e56-4c0b-9b19-fb3418feb502	client.use.lightweight.access.token.enabled	true
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	backchannel.logout.revoke.offline.tokens	false
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	backchannel.logout.session.required	true
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	client_credentials.use_refresh_token	false
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	display.on.consent.screen	false
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	dpop.bound.access.tokens	false
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	exclude.issuer.from.auth.response	false
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	exclude.session.state.from.auth.response	false
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	login_theme	blcks-keycloak
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	oauth2.device.authorization.grant.enabled	true
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	oauth2.jwt.authorization.grant.enabled	false
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	standard.token.exchange.enabled	false
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	use.refresh.tokens	true
6793fcc4-2de6-4a58-962e-37fff70550af	backchannel.logout.revoke.offline.tokens	false
6793fcc4-2de6-4a58-962e-37fff70550af	backchannel.logout.session.required	true
6793fcc4-2de6-4a58-962e-37fff70550af	client_credentials.use_refresh_token	false
6793fcc4-2de6-4a58-962e-37fff70550af	display.on.consent.screen	false
6793fcc4-2de6-4a58-962e-37fff70550af	dpop.bound.access.tokens	false
6793fcc4-2de6-4a58-962e-37fff70550af	exclude.issuer.from.auth.response	false
6793fcc4-2de6-4a58-962e-37fff70550af	exclude.session.state.from.auth.response	false
6793fcc4-2de6-4a58-962e-37fff70550af	login_theme	blcks-keycloak
6793fcc4-2de6-4a58-962e-37fff70550af	oauth2.device.authorization.grant.enabled	false
6793fcc4-2de6-4a58-962e-37fff70550af	oauth2.jwt.authorization.grant.enabled	false
6793fcc4-2de6-4a58-962e-37fff70550af	pkce.code.challenge.method	S256
6793fcc4-2de6-4a58-962e-37fff70550af	post.logout.redirect.uris	http://localhost:4200/*
6793fcc4-2de6-4a58-962e-37fff70550af	standard.token.exchange.enabled	false
6793fcc4-2de6-4a58-962e-37fff70550af	use.refresh.tokens	true
\.


ALTER TABLE public.client_attributes ENABLE TRIGGER ALL;

--
-- Data for Name: client_auth_flow_bindings; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.client_auth_flow_bindings DISABLE TRIGGER ALL;

COPY public.client_auth_flow_bindings (client_id, flow_id, binding_name) FROM stdin;
\.


ALTER TABLE public.client_auth_flow_bindings ENABLE TRIGGER ALL;

--
-- Data for Name: client_initial_access; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.client_initial_access DISABLE TRIGGER ALL;

COPY public.client_initial_access (id, realm_id, "timestamp", expiration, count, remaining_count) FROM stdin;
\.


ALTER TABLE public.client_initial_access ENABLE TRIGGER ALL;

--
-- Data for Name: client_node_registrations; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.client_node_registrations DISABLE TRIGGER ALL;

COPY public.client_node_registrations (client_id, value, name) FROM stdin;
\.


ALTER TABLE public.client_node_registrations ENABLE TRIGGER ALL;

--
-- Data for Name: client_scope; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.client_scope DISABLE TRIGGER ALL;

COPY public.client_scope (id, name, realm_id, description, protocol) FROM stdin;
9bd38d57-bb1d-4c77-bb51-2c33e8909563	offline_access	c98e4221-f981-4c44-9583-8ea686d3acbc	OpenID Connect built-in scope: offline_access	openid-connect
8f4b8c25-349e-4903-9bbb-77de5c2467ba	role_list	c98e4221-f981-4c44-9583-8ea686d3acbc	SAML role list	saml
ccaf2046-8910-43ad-ae96-a991a972081a	saml_organization	c98e4221-f981-4c44-9583-8ea686d3acbc	Organization Membership	saml
9a9eb3d9-f9a3-458c-a908-69abea406ee2	profile	c98e4221-f981-4c44-9583-8ea686d3acbc	OpenID Connect built-in scope: profile	openid-connect
cbda9010-d499-47f5-8c99-b01450b71016	email	c98e4221-f981-4c44-9583-8ea686d3acbc	OpenID Connect built-in scope: email	openid-connect
2f8a647c-1779-46e6-9ed1-339b588ca7c4	address	c98e4221-f981-4c44-9583-8ea686d3acbc	OpenID Connect built-in scope: address	openid-connect
205cd861-8ec1-4ffb-83b5-6182aab8a71e	phone	c98e4221-f981-4c44-9583-8ea686d3acbc	OpenID Connect built-in scope: phone	openid-connect
21fe74ec-f2b2-4db8-a265-f93d5c13799a	roles	c98e4221-f981-4c44-9583-8ea686d3acbc	OpenID Connect scope for add user roles to the access token	openid-connect
534ca9a6-a03a-4d7a-8a98-dcc38ef21037	web-origins	c98e4221-f981-4c44-9583-8ea686d3acbc	OpenID Connect scope for add allowed web origins to the access token	openid-connect
bba6e605-d173-474e-acda-e11466edb849	microprofile-jwt	c98e4221-f981-4c44-9583-8ea686d3acbc	Microprofile - JWT built-in scope	openid-connect
00a1f346-1fec-49df-babc-d4e8bd08f153	acr	c98e4221-f981-4c44-9583-8ea686d3acbc	OpenID Connect scope for add acr (authentication context class reference) to the token	openid-connect
05daeb35-99d4-4e2b-a950-58d5d6216c6d	basic	c98e4221-f981-4c44-9583-8ea686d3acbc	OpenID Connect scope for add all basic claims to the token	openid-connect
cdaee50b-08de-40d2-ba60-da6d1f693ea6	service_account	c98e4221-f981-4c44-9583-8ea686d3acbc	Specific scope for a client enabled for service accounts	openid-connect
29d30eff-1b4e-4329-b636-3d7362d07bb9	organization	c98e4221-f981-4c44-9583-8ea686d3acbc	Additional claims about the organization a subject belongs to	openid-connect
1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	offline_access	blcks	OpenID Connect built-in scope: offline_access	openid-connect
0f037268-a24f-4da2-ae35-4a840f3fa4b0	role_list	blcks	SAML role list	saml
285fa1c7-9e6a-4a45-9ba6-ca1817ed2b8d	saml_organization	blcks	Organization Membership	saml
90548b2e-b1e2-4395-88d9-d528657112cb	profile	blcks	OpenID Connect built-in scope: profile	openid-connect
a8843709-650d-4c4a-8193-c35b6b8c47c1	email	blcks	OpenID Connect built-in scope: email	openid-connect
e4058d2c-2223-4005-b35e-437bf0a30bf3	address	blcks	OpenID Connect built-in scope: address	openid-connect
665919e0-e18b-4807-a013-ace17d283230	phone	blcks	OpenID Connect built-in scope: phone	openid-connect
75af72de-20c4-47c3-be8d-9042267b8d84	roles	blcks	OpenID Connect scope for add user roles to the access token	openid-connect
59c52a83-00cf-4405-a300-d92b1c1fbf7d	web-origins	blcks	OpenID Connect scope for add allowed web origins to the access token	openid-connect
9c443629-40d6-4507-abe9-0d0712226f01	microprofile-jwt	blcks	Microprofile - JWT built-in scope	openid-connect
b91469fc-6d25-428c-a1dd-265c66ff4381	acr	blcks	OpenID Connect scope for add acr (authentication context class reference) to the token	openid-connect
ff3b61c3-a6f5-4045-978d-a5329c7a3116	basic	blcks	OpenID Connect scope for add all basic claims to the token	openid-connect
b750d1b2-5326-4647-89fa-7719de38bede	service_account	blcks	Specific scope for a client enabled for service accounts	openid-connect
1600f974-e913-47a4-9ee4-8cde37ef4063	organization	blcks	Additional claims about the organization a subject belongs to	openid-connect
\.


ALTER TABLE public.client_scope ENABLE TRIGGER ALL;

--
-- Data for Name: client_scope_attributes; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.client_scope_attributes DISABLE TRIGGER ALL;

COPY public.client_scope_attributes (scope_id, value, name) FROM stdin;
9bd38d57-bb1d-4c77-bb51-2c33e8909563	true	display.on.consent.screen
9bd38d57-bb1d-4c77-bb51-2c33e8909563	${offlineAccessScopeConsentText}	consent.screen.text
8f4b8c25-349e-4903-9bbb-77de5c2467ba	true	display.on.consent.screen
8f4b8c25-349e-4903-9bbb-77de5c2467ba	${samlRoleListScopeConsentText}	consent.screen.text
ccaf2046-8910-43ad-ae96-a991a972081a	false	display.on.consent.screen
9a9eb3d9-f9a3-458c-a908-69abea406ee2	true	display.on.consent.screen
9a9eb3d9-f9a3-458c-a908-69abea406ee2	${profileScopeConsentText}	consent.screen.text
9a9eb3d9-f9a3-458c-a908-69abea406ee2	true	include.in.token.scope
cbda9010-d499-47f5-8c99-b01450b71016	true	display.on.consent.screen
cbda9010-d499-47f5-8c99-b01450b71016	${emailScopeConsentText}	consent.screen.text
cbda9010-d499-47f5-8c99-b01450b71016	true	include.in.token.scope
2f8a647c-1779-46e6-9ed1-339b588ca7c4	true	display.on.consent.screen
2f8a647c-1779-46e6-9ed1-339b588ca7c4	${addressScopeConsentText}	consent.screen.text
2f8a647c-1779-46e6-9ed1-339b588ca7c4	true	include.in.token.scope
205cd861-8ec1-4ffb-83b5-6182aab8a71e	true	display.on.consent.screen
205cd861-8ec1-4ffb-83b5-6182aab8a71e	${phoneScopeConsentText}	consent.screen.text
205cd861-8ec1-4ffb-83b5-6182aab8a71e	true	include.in.token.scope
21fe74ec-f2b2-4db8-a265-f93d5c13799a	true	display.on.consent.screen
21fe74ec-f2b2-4db8-a265-f93d5c13799a	${rolesScopeConsentText}	consent.screen.text
21fe74ec-f2b2-4db8-a265-f93d5c13799a	false	include.in.token.scope
534ca9a6-a03a-4d7a-8a98-dcc38ef21037	false	display.on.consent.screen
534ca9a6-a03a-4d7a-8a98-dcc38ef21037		consent.screen.text
534ca9a6-a03a-4d7a-8a98-dcc38ef21037	false	include.in.token.scope
bba6e605-d173-474e-acda-e11466edb849	false	display.on.consent.screen
bba6e605-d173-474e-acda-e11466edb849	true	include.in.token.scope
00a1f346-1fec-49df-babc-d4e8bd08f153	false	display.on.consent.screen
00a1f346-1fec-49df-babc-d4e8bd08f153	false	include.in.token.scope
05daeb35-99d4-4e2b-a950-58d5d6216c6d	false	display.on.consent.screen
05daeb35-99d4-4e2b-a950-58d5d6216c6d	false	include.in.token.scope
cdaee50b-08de-40d2-ba60-da6d1f693ea6	false	display.on.consent.screen
cdaee50b-08de-40d2-ba60-da6d1f693ea6	false	include.in.token.scope
29d30eff-1b4e-4329-b636-3d7362d07bb9	true	display.on.consent.screen
29d30eff-1b4e-4329-b636-3d7362d07bb9	${organizationScopeConsentText}	consent.screen.text
29d30eff-1b4e-4329-b636-3d7362d07bb9	true	include.in.token.scope
1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	true	display.on.consent.screen
1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	${offlineAccessScopeConsentText}	consent.screen.text
0f037268-a24f-4da2-ae35-4a840f3fa4b0	true	display.on.consent.screen
0f037268-a24f-4da2-ae35-4a840f3fa4b0	${samlRoleListScopeConsentText}	consent.screen.text
285fa1c7-9e6a-4a45-9ba6-ca1817ed2b8d	false	display.on.consent.screen
90548b2e-b1e2-4395-88d9-d528657112cb	true	display.on.consent.screen
90548b2e-b1e2-4395-88d9-d528657112cb	${profileScopeConsentText}	consent.screen.text
90548b2e-b1e2-4395-88d9-d528657112cb	true	include.in.token.scope
a8843709-650d-4c4a-8193-c35b6b8c47c1	true	display.on.consent.screen
a8843709-650d-4c4a-8193-c35b6b8c47c1	${emailScopeConsentText}	consent.screen.text
a8843709-650d-4c4a-8193-c35b6b8c47c1	true	include.in.token.scope
e4058d2c-2223-4005-b35e-437bf0a30bf3	true	display.on.consent.screen
e4058d2c-2223-4005-b35e-437bf0a30bf3	${addressScopeConsentText}	consent.screen.text
e4058d2c-2223-4005-b35e-437bf0a30bf3	true	include.in.token.scope
665919e0-e18b-4807-a013-ace17d283230	true	display.on.consent.screen
665919e0-e18b-4807-a013-ace17d283230	${phoneScopeConsentText}	consent.screen.text
665919e0-e18b-4807-a013-ace17d283230	true	include.in.token.scope
75af72de-20c4-47c3-be8d-9042267b8d84	true	display.on.consent.screen
75af72de-20c4-47c3-be8d-9042267b8d84	${rolesScopeConsentText}	consent.screen.text
75af72de-20c4-47c3-be8d-9042267b8d84	false	include.in.token.scope
59c52a83-00cf-4405-a300-d92b1c1fbf7d	false	display.on.consent.screen
59c52a83-00cf-4405-a300-d92b1c1fbf7d		consent.screen.text
59c52a83-00cf-4405-a300-d92b1c1fbf7d	false	include.in.token.scope
9c443629-40d6-4507-abe9-0d0712226f01	false	display.on.consent.screen
9c443629-40d6-4507-abe9-0d0712226f01	true	include.in.token.scope
b91469fc-6d25-428c-a1dd-265c66ff4381	false	display.on.consent.screen
b91469fc-6d25-428c-a1dd-265c66ff4381	false	include.in.token.scope
ff3b61c3-a6f5-4045-978d-a5329c7a3116	false	display.on.consent.screen
ff3b61c3-a6f5-4045-978d-a5329c7a3116	false	include.in.token.scope
b750d1b2-5326-4647-89fa-7719de38bede	false	display.on.consent.screen
b750d1b2-5326-4647-89fa-7719de38bede	false	include.in.token.scope
1600f974-e913-47a4-9ee4-8cde37ef4063	true	display.on.consent.screen
1600f974-e913-47a4-9ee4-8cde37ef4063	${organizationScopeConsentText}	consent.screen.text
1600f974-e913-47a4-9ee4-8cde37ef4063	true	include.in.token.scope
\.


ALTER TABLE public.client_scope_attributes ENABLE TRIGGER ALL;

--
-- Data for Name: client_scope_client; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.client_scope_client DISABLE TRIGGER ALL;

COPY public.client_scope_client (client_id, scope_id, default_scope) FROM stdin;
eb6d8340-1a51-4421-84a5-da93d0df6a38	21fe74ec-f2b2-4db8-a265-f93d5c13799a	t
eb6d8340-1a51-4421-84a5-da93d0df6a38	00a1f346-1fec-49df-babc-d4e8bd08f153	t
eb6d8340-1a51-4421-84a5-da93d0df6a38	cbda9010-d499-47f5-8c99-b01450b71016	t
eb6d8340-1a51-4421-84a5-da93d0df6a38	05daeb35-99d4-4e2b-a950-58d5d6216c6d	t
eb6d8340-1a51-4421-84a5-da93d0df6a38	9a9eb3d9-f9a3-458c-a908-69abea406ee2	t
eb6d8340-1a51-4421-84a5-da93d0df6a38	534ca9a6-a03a-4d7a-8a98-dcc38ef21037	t
eb6d8340-1a51-4421-84a5-da93d0df6a38	2f8a647c-1779-46e6-9ed1-339b588ca7c4	f
eb6d8340-1a51-4421-84a5-da93d0df6a38	9bd38d57-bb1d-4c77-bb51-2c33e8909563	f
eb6d8340-1a51-4421-84a5-da93d0df6a38	bba6e605-d173-474e-acda-e11466edb849	f
eb6d8340-1a51-4421-84a5-da93d0df6a38	205cd861-8ec1-4ffb-83b5-6182aab8a71e	f
eb6d8340-1a51-4421-84a5-da93d0df6a38	29d30eff-1b4e-4329-b636-3d7362d07bb9	f
787040eb-71ba-485d-9a40-f942f6761baf	21fe74ec-f2b2-4db8-a265-f93d5c13799a	t
787040eb-71ba-485d-9a40-f942f6761baf	00a1f346-1fec-49df-babc-d4e8bd08f153	t
787040eb-71ba-485d-9a40-f942f6761baf	cbda9010-d499-47f5-8c99-b01450b71016	t
787040eb-71ba-485d-9a40-f942f6761baf	05daeb35-99d4-4e2b-a950-58d5d6216c6d	t
787040eb-71ba-485d-9a40-f942f6761baf	9a9eb3d9-f9a3-458c-a908-69abea406ee2	t
787040eb-71ba-485d-9a40-f942f6761baf	534ca9a6-a03a-4d7a-8a98-dcc38ef21037	t
787040eb-71ba-485d-9a40-f942f6761baf	2f8a647c-1779-46e6-9ed1-339b588ca7c4	f
787040eb-71ba-485d-9a40-f942f6761baf	9bd38d57-bb1d-4c77-bb51-2c33e8909563	f
787040eb-71ba-485d-9a40-f942f6761baf	bba6e605-d173-474e-acda-e11466edb849	f
787040eb-71ba-485d-9a40-f942f6761baf	205cd861-8ec1-4ffb-83b5-6182aab8a71e	f
787040eb-71ba-485d-9a40-f942f6761baf	29d30eff-1b4e-4329-b636-3d7362d07bb9	f
7ad3f84e-795d-4659-84d1-3756ae45610b	21fe74ec-f2b2-4db8-a265-f93d5c13799a	t
7ad3f84e-795d-4659-84d1-3756ae45610b	00a1f346-1fec-49df-babc-d4e8bd08f153	t
7ad3f84e-795d-4659-84d1-3756ae45610b	cbda9010-d499-47f5-8c99-b01450b71016	t
7ad3f84e-795d-4659-84d1-3756ae45610b	05daeb35-99d4-4e2b-a950-58d5d6216c6d	t
7ad3f84e-795d-4659-84d1-3756ae45610b	9a9eb3d9-f9a3-458c-a908-69abea406ee2	t
7ad3f84e-795d-4659-84d1-3756ae45610b	534ca9a6-a03a-4d7a-8a98-dcc38ef21037	t
7ad3f84e-795d-4659-84d1-3756ae45610b	2f8a647c-1779-46e6-9ed1-339b588ca7c4	f
7ad3f84e-795d-4659-84d1-3756ae45610b	9bd38d57-bb1d-4c77-bb51-2c33e8909563	f
7ad3f84e-795d-4659-84d1-3756ae45610b	bba6e605-d173-474e-acda-e11466edb849	f
7ad3f84e-795d-4659-84d1-3756ae45610b	205cd861-8ec1-4ffb-83b5-6182aab8a71e	f
7ad3f84e-795d-4659-84d1-3756ae45610b	29d30eff-1b4e-4329-b636-3d7362d07bb9	f
edd1ce3b-1769-411f-9c34-7c6a35793bc0	21fe74ec-f2b2-4db8-a265-f93d5c13799a	t
edd1ce3b-1769-411f-9c34-7c6a35793bc0	00a1f346-1fec-49df-babc-d4e8bd08f153	t
edd1ce3b-1769-411f-9c34-7c6a35793bc0	cbda9010-d499-47f5-8c99-b01450b71016	t
edd1ce3b-1769-411f-9c34-7c6a35793bc0	05daeb35-99d4-4e2b-a950-58d5d6216c6d	t
edd1ce3b-1769-411f-9c34-7c6a35793bc0	9a9eb3d9-f9a3-458c-a908-69abea406ee2	t
edd1ce3b-1769-411f-9c34-7c6a35793bc0	534ca9a6-a03a-4d7a-8a98-dcc38ef21037	t
edd1ce3b-1769-411f-9c34-7c6a35793bc0	2f8a647c-1779-46e6-9ed1-339b588ca7c4	f
edd1ce3b-1769-411f-9c34-7c6a35793bc0	9bd38d57-bb1d-4c77-bb51-2c33e8909563	f
edd1ce3b-1769-411f-9c34-7c6a35793bc0	bba6e605-d173-474e-acda-e11466edb849	f
edd1ce3b-1769-411f-9c34-7c6a35793bc0	205cd861-8ec1-4ffb-83b5-6182aab8a71e	f
edd1ce3b-1769-411f-9c34-7c6a35793bc0	29d30eff-1b4e-4329-b636-3d7362d07bb9	f
a648e07c-648d-4524-a9aa-e137126e08f6	21fe74ec-f2b2-4db8-a265-f93d5c13799a	t
a648e07c-648d-4524-a9aa-e137126e08f6	00a1f346-1fec-49df-babc-d4e8bd08f153	t
a648e07c-648d-4524-a9aa-e137126e08f6	cbda9010-d499-47f5-8c99-b01450b71016	t
a648e07c-648d-4524-a9aa-e137126e08f6	05daeb35-99d4-4e2b-a950-58d5d6216c6d	t
a648e07c-648d-4524-a9aa-e137126e08f6	9a9eb3d9-f9a3-458c-a908-69abea406ee2	t
a648e07c-648d-4524-a9aa-e137126e08f6	534ca9a6-a03a-4d7a-8a98-dcc38ef21037	t
a648e07c-648d-4524-a9aa-e137126e08f6	2f8a647c-1779-46e6-9ed1-339b588ca7c4	f
a648e07c-648d-4524-a9aa-e137126e08f6	9bd38d57-bb1d-4c77-bb51-2c33e8909563	f
a648e07c-648d-4524-a9aa-e137126e08f6	bba6e605-d173-474e-acda-e11466edb849	f
a648e07c-648d-4524-a9aa-e137126e08f6	205cd861-8ec1-4ffb-83b5-6182aab8a71e	f
a648e07c-648d-4524-a9aa-e137126e08f6	29d30eff-1b4e-4329-b636-3d7362d07bb9	f
8205c0a6-60b1-41fe-acec-1c1ba5098159	21fe74ec-f2b2-4db8-a265-f93d5c13799a	t
8205c0a6-60b1-41fe-acec-1c1ba5098159	00a1f346-1fec-49df-babc-d4e8bd08f153	t
8205c0a6-60b1-41fe-acec-1c1ba5098159	cbda9010-d499-47f5-8c99-b01450b71016	t
8205c0a6-60b1-41fe-acec-1c1ba5098159	05daeb35-99d4-4e2b-a950-58d5d6216c6d	t
8205c0a6-60b1-41fe-acec-1c1ba5098159	9a9eb3d9-f9a3-458c-a908-69abea406ee2	t
8205c0a6-60b1-41fe-acec-1c1ba5098159	534ca9a6-a03a-4d7a-8a98-dcc38ef21037	t
8205c0a6-60b1-41fe-acec-1c1ba5098159	2f8a647c-1779-46e6-9ed1-339b588ca7c4	f
8205c0a6-60b1-41fe-acec-1c1ba5098159	9bd38d57-bb1d-4c77-bb51-2c33e8909563	f
8205c0a6-60b1-41fe-acec-1c1ba5098159	bba6e605-d173-474e-acda-e11466edb849	f
8205c0a6-60b1-41fe-acec-1c1ba5098159	205cd861-8ec1-4ffb-83b5-6182aab8a71e	f
8205c0a6-60b1-41fe-acec-1c1ba5098159	29d30eff-1b4e-4329-b636-3d7362d07bb9	f
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	90548b2e-b1e2-4395-88d9-d528657112cb	t
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	b91469fc-6d25-428c-a1dd-265c66ff4381	t
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	75af72de-20c4-47c3-be8d-9042267b8d84	t
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	59c52a83-00cf-4405-a300-d92b1c1fbf7d	t
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	a8843709-650d-4c4a-8193-c35b6b8c47c1	t
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	ff3b61c3-a6f5-4045-978d-a5329c7a3116	t
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	f
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	e4058d2c-2223-4005-b35e-437bf0a30bf3	f
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	1600f974-e913-47a4-9ee4-8cde37ef4063	f
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	665919e0-e18b-4807-a013-ace17d283230	f
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	9c443629-40d6-4507-abe9-0d0712226f01	f
cb62a428-ef52-427a-9325-a6c36eb4a101	90548b2e-b1e2-4395-88d9-d528657112cb	t
cb62a428-ef52-427a-9325-a6c36eb4a101	b91469fc-6d25-428c-a1dd-265c66ff4381	t
cb62a428-ef52-427a-9325-a6c36eb4a101	75af72de-20c4-47c3-be8d-9042267b8d84	t
cb62a428-ef52-427a-9325-a6c36eb4a101	59c52a83-00cf-4405-a300-d92b1c1fbf7d	t
cb62a428-ef52-427a-9325-a6c36eb4a101	a8843709-650d-4c4a-8193-c35b6b8c47c1	t
cb62a428-ef52-427a-9325-a6c36eb4a101	ff3b61c3-a6f5-4045-978d-a5329c7a3116	t
cb62a428-ef52-427a-9325-a6c36eb4a101	1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	f
cb62a428-ef52-427a-9325-a6c36eb4a101	e4058d2c-2223-4005-b35e-437bf0a30bf3	f
cb62a428-ef52-427a-9325-a6c36eb4a101	1600f974-e913-47a4-9ee4-8cde37ef4063	f
cb62a428-ef52-427a-9325-a6c36eb4a101	665919e0-e18b-4807-a013-ace17d283230	f
cb62a428-ef52-427a-9325-a6c36eb4a101	9c443629-40d6-4507-abe9-0d0712226f01	f
152c6090-0e56-4c0b-9b19-fb3418feb502	90548b2e-b1e2-4395-88d9-d528657112cb	t
152c6090-0e56-4c0b-9b19-fb3418feb502	b91469fc-6d25-428c-a1dd-265c66ff4381	t
152c6090-0e56-4c0b-9b19-fb3418feb502	75af72de-20c4-47c3-be8d-9042267b8d84	t
152c6090-0e56-4c0b-9b19-fb3418feb502	59c52a83-00cf-4405-a300-d92b1c1fbf7d	t
152c6090-0e56-4c0b-9b19-fb3418feb502	a8843709-650d-4c4a-8193-c35b6b8c47c1	t
152c6090-0e56-4c0b-9b19-fb3418feb502	ff3b61c3-a6f5-4045-978d-a5329c7a3116	t
152c6090-0e56-4c0b-9b19-fb3418feb502	1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	f
152c6090-0e56-4c0b-9b19-fb3418feb502	e4058d2c-2223-4005-b35e-437bf0a30bf3	f
152c6090-0e56-4c0b-9b19-fb3418feb502	1600f974-e913-47a4-9ee4-8cde37ef4063	f
152c6090-0e56-4c0b-9b19-fb3418feb502	665919e0-e18b-4807-a013-ace17d283230	f
152c6090-0e56-4c0b-9b19-fb3418feb502	9c443629-40d6-4507-abe9-0d0712226f01	f
44ff86ca-1374-48aa-833a-d251ba246e37	90548b2e-b1e2-4395-88d9-d528657112cb	t
44ff86ca-1374-48aa-833a-d251ba246e37	b91469fc-6d25-428c-a1dd-265c66ff4381	t
44ff86ca-1374-48aa-833a-d251ba246e37	75af72de-20c4-47c3-be8d-9042267b8d84	t
44ff86ca-1374-48aa-833a-d251ba246e37	59c52a83-00cf-4405-a300-d92b1c1fbf7d	t
44ff86ca-1374-48aa-833a-d251ba246e37	a8843709-650d-4c4a-8193-c35b6b8c47c1	t
44ff86ca-1374-48aa-833a-d251ba246e37	ff3b61c3-a6f5-4045-978d-a5329c7a3116	t
44ff86ca-1374-48aa-833a-d251ba246e37	1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	f
44ff86ca-1374-48aa-833a-d251ba246e37	e4058d2c-2223-4005-b35e-437bf0a30bf3	f
44ff86ca-1374-48aa-833a-d251ba246e37	1600f974-e913-47a4-9ee4-8cde37ef4063	f
44ff86ca-1374-48aa-833a-d251ba246e37	665919e0-e18b-4807-a013-ace17d283230	f
44ff86ca-1374-48aa-833a-d251ba246e37	9c443629-40d6-4507-abe9-0d0712226f01	f
85e9f191-0d60-4ab2-9721-f499ba891837	90548b2e-b1e2-4395-88d9-d528657112cb	t
85e9f191-0d60-4ab2-9721-f499ba891837	b91469fc-6d25-428c-a1dd-265c66ff4381	t
85e9f191-0d60-4ab2-9721-f499ba891837	75af72de-20c4-47c3-be8d-9042267b8d84	t
85e9f191-0d60-4ab2-9721-f499ba891837	59c52a83-00cf-4405-a300-d92b1c1fbf7d	t
85e9f191-0d60-4ab2-9721-f499ba891837	a8843709-650d-4c4a-8193-c35b6b8c47c1	t
85e9f191-0d60-4ab2-9721-f499ba891837	ff3b61c3-a6f5-4045-978d-a5329c7a3116	t
85e9f191-0d60-4ab2-9721-f499ba891837	1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	f
85e9f191-0d60-4ab2-9721-f499ba891837	e4058d2c-2223-4005-b35e-437bf0a30bf3	f
85e9f191-0d60-4ab2-9721-f499ba891837	1600f974-e913-47a4-9ee4-8cde37ef4063	f
85e9f191-0d60-4ab2-9721-f499ba891837	665919e0-e18b-4807-a013-ace17d283230	f
85e9f191-0d60-4ab2-9721-f499ba891837	9c443629-40d6-4507-abe9-0d0712226f01	f
dfff55ee-f6dd-41a1-ad67-62249befee37	90548b2e-b1e2-4395-88d9-d528657112cb	t
dfff55ee-f6dd-41a1-ad67-62249befee37	b91469fc-6d25-428c-a1dd-265c66ff4381	t
dfff55ee-f6dd-41a1-ad67-62249befee37	75af72de-20c4-47c3-be8d-9042267b8d84	t
dfff55ee-f6dd-41a1-ad67-62249befee37	59c52a83-00cf-4405-a300-d92b1c1fbf7d	t
dfff55ee-f6dd-41a1-ad67-62249befee37	a8843709-650d-4c4a-8193-c35b6b8c47c1	t
dfff55ee-f6dd-41a1-ad67-62249befee37	ff3b61c3-a6f5-4045-978d-a5329c7a3116	t
dfff55ee-f6dd-41a1-ad67-62249befee37	1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	f
dfff55ee-f6dd-41a1-ad67-62249befee37	e4058d2c-2223-4005-b35e-437bf0a30bf3	f
dfff55ee-f6dd-41a1-ad67-62249befee37	1600f974-e913-47a4-9ee4-8cde37ef4063	f
dfff55ee-f6dd-41a1-ad67-62249befee37	665919e0-e18b-4807-a013-ace17d283230	f
dfff55ee-f6dd-41a1-ad67-62249befee37	9c443629-40d6-4507-abe9-0d0712226f01	f
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	90548b2e-b1e2-4395-88d9-d528657112cb	t
6793fcc4-2de6-4a58-962e-37fff70550af	90548b2e-b1e2-4395-88d9-d528657112cb	t
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	b91469fc-6d25-428c-a1dd-265c66ff4381	t
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	75af72de-20c4-47c3-be8d-9042267b8d84	t
6793fcc4-2de6-4a58-962e-37fff70550af	b91469fc-6d25-428c-a1dd-265c66ff4381	t
6793fcc4-2de6-4a58-962e-37fff70550af	75af72de-20c4-47c3-be8d-9042267b8d84	t
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	59c52a83-00cf-4405-a300-d92b1c1fbf7d	t
6793fcc4-2de6-4a58-962e-37fff70550af	59c52a83-00cf-4405-a300-d92b1c1fbf7d	t
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	a8843709-650d-4c4a-8193-c35b6b8c47c1	t
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	ff3b61c3-a6f5-4045-978d-a5329c7a3116	t
6793fcc4-2de6-4a58-962e-37fff70550af	a8843709-650d-4c4a-8193-c35b6b8c47c1	t
6793fcc4-2de6-4a58-962e-37fff70550af	ff3b61c3-a6f5-4045-978d-a5329c7a3116	t
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	f
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	e4058d2c-2223-4005-b35e-437bf0a30bf3	f
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	1600f974-e913-47a4-9ee4-8cde37ef4063	f
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	665919e0-e18b-4807-a013-ace17d283230	f
deedc2bb-7bc2-4488-bf77-0f51a7bceddb	9c443629-40d6-4507-abe9-0d0712226f01	f
6793fcc4-2de6-4a58-962e-37fff70550af	1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	f
6793fcc4-2de6-4a58-962e-37fff70550af	e4058d2c-2223-4005-b35e-437bf0a30bf3	f
6793fcc4-2de6-4a58-962e-37fff70550af	1600f974-e913-47a4-9ee4-8cde37ef4063	f
6793fcc4-2de6-4a58-962e-37fff70550af	665919e0-e18b-4807-a013-ace17d283230	f
6793fcc4-2de6-4a58-962e-37fff70550af	9c443629-40d6-4507-abe9-0d0712226f01	f
\.


ALTER TABLE public.client_scope_client ENABLE TRIGGER ALL;

--
-- Data for Name: client_scope_role_mapping; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.client_scope_role_mapping DISABLE TRIGGER ALL;

COPY public.client_scope_role_mapping (scope_id, role_id) FROM stdin;
9bd38d57-bb1d-4c77-bb51-2c33e8909563	26cdb7e7-b1d0-4179-a1bf-ce421e21c68a
1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	8612d14b-4ec2-4ba2-8088-60a00f0860d8
\.


ALTER TABLE public.client_scope_role_mapping ENABLE TRIGGER ALL;

--
-- Data for Name: component; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.component DISABLE TRIGGER ALL;

COPY public.component (id, name, parent_id, provider_id, provider_type, realm_id, sub_type) FROM stdin;
171f03e8-b701-48d0-9543-f3abe21ce6ee	Trusted Hosts	c98e4221-f981-4c44-9583-8ea686d3acbc	trusted-hosts	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	c98e4221-f981-4c44-9583-8ea686d3acbc	anonymous
769aca56-20fc-450b-832b-4f5966f09884	Consent Required	c98e4221-f981-4c44-9583-8ea686d3acbc	consent-required	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	c98e4221-f981-4c44-9583-8ea686d3acbc	anonymous
58eb87ee-1b66-4401-8545-78e254611147	Full Scope Disabled	c98e4221-f981-4c44-9583-8ea686d3acbc	scope	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	c98e4221-f981-4c44-9583-8ea686d3acbc	anonymous
ea4ee0e5-f129-465f-b6d7-3d7cd56e1a9c	Max Clients Limit	c98e4221-f981-4c44-9583-8ea686d3acbc	max-clients	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	c98e4221-f981-4c44-9583-8ea686d3acbc	anonymous
6e2670a0-7ff6-4da1-b1e7-de93736d869b	Allowed Protocol Mapper Types	c98e4221-f981-4c44-9583-8ea686d3acbc	allowed-protocol-mappers	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	c98e4221-f981-4c44-9583-8ea686d3acbc	anonymous
744fa200-a5d8-41b7-97ec-5be6f90d1559	Allowed Client Scopes	c98e4221-f981-4c44-9583-8ea686d3acbc	allowed-client-templates	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	c98e4221-f981-4c44-9583-8ea686d3acbc	anonymous
8cbf0e61-abf9-4de0-8e38-fe2d8b895c41	Allowed Protocol Mapper Types	c98e4221-f981-4c44-9583-8ea686d3acbc	allowed-protocol-mappers	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	c98e4221-f981-4c44-9583-8ea686d3acbc	authenticated
728b9f7b-72ba-4a38-9a79-2c99340f03ff	Allowed Client Scopes	c98e4221-f981-4c44-9583-8ea686d3acbc	allowed-client-templates	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	c98e4221-f981-4c44-9583-8ea686d3acbc	authenticated
bdb48290-c21e-4471-bc0b-b2f6bd872eb1	rsa-generated	c98e4221-f981-4c44-9583-8ea686d3acbc	rsa-generated	org.keycloak.keys.KeyProvider	c98e4221-f981-4c44-9583-8ea686d3acbc	\N
a3e9b8c3-d514-4397-bcbc-22bf9aece30f	rsa-enc-generated	c98e4221-f981-4c44-9583-8ea686d3acbc	rsa-enc-generated	org.keycloak.keys.KeyProvider	c98e4221-f981-4c44-9583-8ea686d3acbc	\N
96303545-e8bc-4d4b-8d7f-0a9537287508	hmac-generated-hs512	c98e4221-f981-4c44-9583-8ea686d3acbc	hmac-generated	org.keycloak.keys.KeyProvider	c98e4221-f981-4c44-9583-8ea686d3acbc	\N
97df4a7c-9eb4-482f-aea8-916160e68815	aes-generated	c98e4221-f981-4c44-9583-8ea686d3acbc	aes-generated	org.keycloak.keys.KeyProvider	c98e4221-f981-4c44-9583-8ea686d3acbc	\N
15cfbb3d-c90b-4281-b773-0313acec9170	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	declarative-user-profile	org.keycloak.userprofile.UserProfileProvider	c98e4221-f981-4c44-9583-8ea686d3acbc	\N
853e07d7-3316-48e5-af23-67b2bde1eb69	rsa-generated	blcks	rsa-generated	org.keycloak.keys.KeyProvider	blcks	\N
e41ac5b5-4628-4b86-be3b-a54451291419	rsa-enc-generated	blcks	rsa-enc-generated	org.keycloak.keys.KeyProvider	blcks	\N
5258c800-3d6c-41bd-a127-a2ffb3a7b205	hmac-generated-hs512	blcks	hmac-generated	org.keycloak.keys.KeyProvider	blcks	\N
5d2c6d95-8b7e-4d9b-a748-108e3766c104	aes-generated	blcks	aes-generated	org.keycloak.keys.KeyProvider	blcks	\N
2f6e3980-3c8b-44b0-aa45-5ce246c660f0	Trusted Hosts	blcks	trusted-hosts	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	blcks	anonymous
7554add3-841d-44bb-b902-64988bfcea25	Consent Required	blcks	consent-required	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	blcks	anonymous
de696fd9-3158-4076-9cf7-39159e007346	Full Scope Disabled	blcks	scope	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	blcks	anonymous
26378609-132e-4aee-8985-0e6c39273085	Max Clients Limit	blcks	max-clients	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	blcks	anonymous
6d379ab9-2307-4468-b0de-509ef0bcf11f	Allowed Protocol Mapper Types	blcks	allowed-protocol-mappers	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	blcks	anonymous
8adce10e-5e4c-44a6-8a41-087feb85c369	Allowed Client Scopes	blcks	allowed-client-templates	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	blcks	anonymous
9ef0e8e7-1232-4c2a-97fb-cbbfd6b89620	Allowed Protocol Mapper Types	blcks	allowed-protocol-mappers	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	blcks	authenticated
0d49cbfc-2653-433d-8106-b91f857635b5	Allowed Client Scopes	blcks	allowed-client-templates	org.keycloak.services.clientregistration.policy.ClientRegistrationPolicy	blcks	authenticated
\.


ALTER TABLE public.component ENABLE TRIGGER ALL;

--
-- Data for Name: component_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.component_config DISABLE TRIGGER ALL;

COPY public.component_config (id, component_id, name, value) FROM stdin;
fa445fd1-0c18-4828-b261-56922979192e	171f03e8-b701-48d0-9543-f3abe21ce6ee	host-sending-registration-request-must-match	true
179c2eb8-e04d-408d-b22b-333286cf00d5	171f03e8-b701-48d0-9543-f3abe21ce6ee	client-uris-must-match	true
8c89a66e-6e6c-4488-b6bd-33d13b977dad	ea4ee0e5-f129-465f-b6d7-3d7cd56e1a9c	max-clients	200
8405626f-2c1f-4144-b768-6d981f669afe	8cbf0e61-abf9-4de0-8e38-fe2d8b895c41	allowed-protocol-mapper-types	oidc-full-name-mapper
eb928afd-bb1c-476c-b039-18ce7198b041	8cbf0e61-abf9-4de0-8e38-fe2d8b895c41	allowed-protocol-mapper-types	oidc-address-mapper
57e75722-0857-44b4-8295-74eab0eb285d	8cbf0e61-abf9-4de0-8e38-fe2d8b895c41	allowed-protocol-mapper-types	saml-user-property-mapper
2da37146-d3cb-4ce2-a048-729140deee7b	8cbf0e61-abf9-4de0-8e38-fe2d8b895c41	allowed-protocol-mapper-types	saml-role-list-mapper
98a9d8ca-6073-4101-955f-17dc1f14def1	8cbf0e61-abf9-4de0-8e38-fe2d8b895c41	allowed-protocol-mapper-types	oidc-usermodel-attribute-mapper
2e992f1b-20d0-471a-bcfd-c97e6c902819	8cbf0e61-abf9-4de0-8e38-fe2d8b895c41	allowed-protocol-mapper-types	saml-user-attribute-mapper
f6885943-3296-45fb-90dc-cd976ed6ecf3	8cbf0e61-abf9-4de0-8e38-fe2d8b895c41	allowed-protocol-mapper-types	oidc-sha256-pairwise-sub-mapper
7b3851e1-f855-42a1-9c64-0211ebe5180f	8cbf0e61-abf9-4de0-8e38-fe2d8b895c41	allowed-protocol-mapper-types	oidc-usermodel-property-mapper
0a3662de-6e28-4d4e-99af-ba63b5beb820	6e2670a0-7ff6-4da1-b1e7-de93736d869b	allowed-protocol-mapper-types	saml-role-list-mapper
36fc77a0-cb74-4457-aeea-9981f35a6351	6e2670a0-7ff6-4da1-b1e7-de93736d869b	allowed-protocol-mapper-types	oidc-full-name-mapper
be0e7786-5ba7-499b-bd89-a32b95ac568a	6e2670a0-7ff6-4da1-b1e7-de93736d869b	allowed-protocol-mapper-types	oidc-usermodel-attribute-mapper
92868a8f-6943-4085-a670-4c0a5d190ce5	6e2670a0-7ff6-4da1-b1e7-de93736d869b	allowed-protocol-mapper-types	oidc-sha256-pairwise-sub-mapper
54013c0b-f05d-4e51-954d-9946ecbf97b3	6e2670a0-7ff6-4da1-b1e7-de93736d869b	allowed-protocol-mapper-types	oidc-address-mapper
3cfff49d-7e19-4b3d-b0c8-eb5711e46fc7	6e2670a0-7ff6-4da1-b1e7-de93736d869b	allowed-protocol-mapper-types	saml-user-attribute-mapper
113104e5-42a8-4d16-8d50-c9dee043c07e	6e2670a0-7ff6-4da1-b1e7-de93736d869b	allowed-protocol-mapper-types	saml-user-property-mapper
0c349f89-6f9d-4839-a81c-cf8337f9b3ad	6e2670a0-7ff6-4da1-b1e7-de93736d869b	allowed-protocol-mapper-types	oidc-usermodel-property-mapper
010cc072-f731-4d5e-83ef-6e8855fe31c8	728b9f7b-72ba-4a38-9a79-2c99340f03ff	allow-default-scopes	true
2a716bb8-b624-41ba-88d8-8fed849f2b06	744fa200-a5d8-41b7-97ec-5be6f90d1559	allow-default-scopes	true
10ce0dc1-d81a-45bf-ae8d-b84a2906e112	bdb48290-c21e-4471-bc0b-b2f6bd872eb1	certificate	MIICmzCCAYMCBgGgFW5F9jANBgkqhkiG9w0BAQsFADARMQ8wDQYDVQQDDAZtYXN0ZXIwHhcNMjYwODE4MTUxMDQzWhcNMzYwODE4MTUxMjIzWjARMQ8wDQYDVQQDDAZtYXN0ZXIwggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIBAQDG75LdBBBRyhzSSgigowbeHX9PSqU7DGvDhD2z8zcMqa+8g2W+D/KoopnjvnyFIQc39NmIQc9xSw3ncRTD68G2AwYkzincF7VS8giEPSdnnJcKWlnmf5J+loOLkpnoU/N0s0YbptAlv2rSGBx1iXlzGq55YUvDmt/0+QgLWrMoy5VP/ESR42glfML6gF4QrrEz/yq5vibv7tY75WIBzbC297Eo50e32hMOfvzlHicUO5daS5RhIBy9I2kD5YqUU/MQgqwq/xDA8TULzWSF1uJfjOyCnkDKgMsTXvjXNSMkjjE4Z78OyMUmdJhamImp7hPnxD5BDSfLHcovUQiCb0OtAgMBAAEwDQYJKoZIhvcNAQELBQADggEBABZEIbnAC+UxkW5dNi8Gd7K8Xr6cZnc9cNV3gBzZyAKirL4uN39yXV9SO+IJukjCxTOlhqiekRn9SalY5kUPqZ8X5WkGLdsOy//YMrPfTfFJWMBobm0qmjGH6krHN9uxkkPmwGzUJzAMyhDrtW0NeUDQyRUzQKtFweI+UUhVO4Z9OX5dp+qWqNGecWiUEUHgefYq5neUeI6ESFs+arVXMkJKPzZBPZlxTP+WuSYavmoeIWwAcpuIsVXBqzNWilpSS2XqxG7T+yRT9RN9FxlZuvufRgiKP7mJpnegmVvI5IgARYufXPq35jbSr6fnzdrWQsdz9oRew4n9Np++Vu0mbOk=
0fe82fc2-4d7e-4c5e-8fb9-46d80053613b	bdb48290-c21e-4471-bc0b-b2f6bd872eb1	priority	100
2d158afe-a69e-4e1b-bff1-3209567cb4ba	bdb48290-c21e-4471-bc0b-b2f6bd872eb1	privateKey	MIIEogIBAAKCAQEAxu+S3QQQUcoc0koIoKMG3h1/T0qlOwxrw4Q9s/M3DKmvvINlvg/yqKKZ4758hSEHN/TZiEHPcUsN53EUw+vBtgMGJM4p3Be1UvIIhD0nZ5yXClpZ5n+SfpaDi5KZ6FPzdLNGG6bQJb9q0hgcdYl5cxqueWFLw5rf9PkIC1qzKMuVT/xEkeNoJXzC+oBeEK6xM/8qub4m7+7WO+ViAc2wtvexKOdHt9oTDn785R4nFDuXWkuUYSAcvSNpA+WKlFPzEIKsKv8QwPE1C81khdbiX4zsgp5AyoDLE1741zUjJI4xOGe/DsjFJnSYWpiJqe4T58Q+QQ0nyx3KL1EIgm9DrQIDAQABAoH/W1iM8NXgDuF/dBAKmVHcFW5cYH+MeOpH978BL8ZXwLjDhdkDHs+AqdTMu1NiwFgqHsePTo6DC/XERkGzOnZ573MnOKWlEvecvjl+YtPlBCG8n3eQg2z3F3YfCp4f9Br+vAqVmdAL3UlhacpbrWmZGs4yaNad5qaqFd9DxYyGng2neAsi+bFiF/SGHFyZd6tAdTlcRByjStzzxaS2jKuLNLotUu3GK/g1uXkGxFAZcveZaaTGT+fLA6J5F6zqoIoBm5T4reBnYnHoJ8DfG5wqbPML9BT8Che3gqQSkE5w5tcmgmqfM/2bAOWImzcVYdOVYYa2S0oSFiGrjh6dkm7JAoGBAOY8ZPUgSBHs9BMwHvwTR+7bNGvd/IMBYx6trWfIKRYiPM55xIpyyMy3ukByn5FBDYdKU9O+EJ8BaMhOl6tZwy/QFt/0AmCaFaOY/T/xhT2n1cjRt04tb/ARNwoU/ZeB5HXQtYoVi2k1A+PnN0/bG8o2xkJZ7IgODHQJG+NKP1iVAoGBAN0yhVTY4QH4NJXy6zcGEougKtr5N487vx/nhI8zsNBsuL6jlKRxEp8Y2RizFuMAcSR3+RY2NsoFtrxOn9iwlwFvRPgum2CjUkbbwrDp8lBAHxSodIfa2yi/00D14GxdxrErcXVI63SQofN91fpUu+5s6i5iK3sYa+sjubpqt0C5AoGBAMgFIBB1gydPnJwu6jxE4/F3LwunR4Do65vzdvr6wfcgt4MJ9t3w6tIvq/fhnQ8sXPx0bm8+aGI7bzTWUp3i1dfsCHN4IbibJMGEYD/1K7Rs4yYcTAv3HZCK5C42HjpJ9pkEQTM9lGhKTp7oeP0/dd0vyP5L8VoiGl+Uqk3Ea1QhAoGBAItcKxi703d0M11NwNfX4ZNKg/WWEmURlWa6bI/0Vy/Zb8PcN+gqvTqzYwPmwUKfoqkBVVOjMH2zf9/AAYF6MIlc2y0p4AbQnyO5jT39Bwd8fph7UX/OaUmRIb3Jq21a37X70u271WyJOx+3Zjrja8vZnuk+PHq/di6dQYSre20xAoGAGAqyCjXnxMazmpORpRdPqquhWg80cRojF+Mbl+hOMfptELm7JlBqW1IJPmJWLso0J56VrUk2MjGPAxBQ21bePXIXKJ0yCGknv+LnAYI8rdbe62SKx4Z8HNr4tDCK/dE3Aqw6OoUPqvOZdi8pgNON5zsGfAPvwBfvBCvEjk98qRg=
f8fe49f4-d8df-487a-a7f9-493a53dacd88	bdb48290-c21e-4471-bc0b-b2f6bd872eb1	keyUse	SIG
633c6994-d865-41a7-b6ca-c2a7e3f4ad6b	15cfbb3d-c90b-4281-b773-0313acec9170	kc.user.profile.config	{"attributes":[{"name":"username","displayName":"${username}","validations":{"length":{"min":3,"max":255},"username-prohibited-characters":{},"up-username-not-idn-homograph":{}},"permissions":{"view":["admin","user"],"edit":["admin","user"]},"multivalued":false},{"name":"email","displayName":"${email}","validations":{"email":{},"length":{"max":255}},"permissions":{"view":["admin","user"],"edit":["admin","user"]},"multivalued":false},{"name":"firstName","displayName":"${firstName}","validations":{"length":{"max":255},"person-name-prohibited-characters":{}},"permissions":{"view":["admin","user"],"edit":["admin","user"]},"multivalued":false},{"name":"lastName","displayName":"${lastName}","validations":{"length":{"max":255},"person-name-prohibited-characters":{}},"permissions":{"view":["admin","user"],"edit":["admin","user"]},"multivalued":false}],"groups":[{"name":"user-metadata","displayHeader":"User metadata","displayDescription":"Attributes, which refer to user metadata"}]}
c4c241e5-657e-491c-90c3-666283e9c42a	97df4a7c-9eb4-482f-aea8-916160e68815	secret	vfUQnP--rtoXNrlX28izIg
77c10626-5c4f-4d96-953b-269f15baae2d	97df4a7c-9eb4-482f-aea8-916160e68815	kid	04ee0888-8ce4-4fcd-b064-1f61cc355c5a
b2131070-0e3c-4005-a7fe-762885b9c8e0	97df4a7c-9eb4-482f-aea8-916160e68815	priority	100
18b34632-a8f8-4bdf-8d30-7c5af67ef1b3	a3e9b8c3-d514-4397-bcbc-22bf9aece30f	priority	100
ae0e17c2-3c5a-477d-a962-4e6591ddf8dc	a3e9b8c3-d514-4397-bcbc-22bf9aece30f	algorithm	RSA-OAEP
686981a2-5942-4a7d-a031-b34a164c01d3	a3e9b8c3-d514-4397-bcbc-22bf9aece30f	keyUse	ENC
bb7deae1-9f82-46ed-8a37-1404c7697373	a3e9b8c3-d514-4397-bcbc-22bf9aece30f	privateKey	MIIEpAIBAAKCAQEAy1d8bXJQOowFcKeXsq1CZ9f7NgnATm49lNyz/TVvBcF8JlOSf99Nfyi4UEHBrQGq16bHZooISSmd0NnHBKeVgoTB/xbuB5Hc0GBqTgsxGflgXw359YbIPkugAeW2h8lcickO1DOJMJKCPS98DeinGAv4YReYtbQpYcfnxuxJJq3wISjxLjK/kYGU9vpUEVK4HcuuTjlaw7i/57vSDwYho3RdbYiqxzIiiun0MPVfwCyi1qBTZtr2RAlTEL3Ta3rs8xOmTFhlDkj5lWALL8qxTN2k2Wx2EVGtVvNrgUYPidIaEAMfWq+HDhrVoYY7SCA2bhedMjs5iSGNSrgpiMGeGQIDAQABAoIBABAbKuDkaBRrGNc2fx6I+LSO9/fsx82uj7Ql0x/gRp33GGVUw0rbniDPUeIRg0y30Bdqv2qQzl01LanoRgpJV99RsqgI4eu5kvryWBk8a7Q5+3cr/TuEZIICrXbZAh85RNopEcKfHmO5hxVfmHzli66s7AyMuOzTi1+SXPp1psmoYvjD731f/xg7nH3NMY50aoOCWKBCy3tDnC4d9ChCKmZCvwF3RUHsHfB/32YLnp0t9/IgcnTU377qqEjzhYj1FyqDNiDKja4qq9+D9z9hYr/p2huott9yOgbHYNoMhx+3+mnUXRi8DMajy0gnu8kDNc+Ywc+TbjZrd8BDr0RsC7ECgYEA/zmt0H+sCFLraX2fxRZ9rKfP8tdd0lTYlgDIqDqfSdAeJi89IIgTcpPnfCLqm0FjlXmjJqAzeNqrPkbZAZZOLmqpkssqkCrLb9M2q1V3/CcLEgX5xMCVYFd1rY53Egjv5w+78ntnKZhaTND0xOMfi3QsdzkxmWVzbwUyFb7Kw40CgYEAy/V9xzT8wWRtM6PhOSNF1RGhxeOtb2CrBz8SOBJTrQwkS3PWuUjdsg4ZTq7DLWaK278b0h6E8Kx3hLTLytsDNsj/9zJv17alCdK9YkCSz+lhcPhLwYhPVpCoayzJHPR5vbyglsxjKvm+RQ6OzWaUuTz14Q/PS4UxoswWAT2k+70CgYEAknWe8M7TAdPTk62rSYYmiDWkd05vYIuf3jSE8UTys4DiTDc/dLOhtVZ6uBmxV3amltg+b6Pu5aNWMV6mmOqP4sMCnGJKAoEMTRd/f8KEIAanq6gSNH3vOmH1/aqLWaYXRRkaWYPHJ29uIjamv3U2XOhFvATuGYDGRSdOHnxmDuECgYEAgDNczhxmS4E+itkVtn6PZHBiySplV77hgfqJDyml4v3gynSToX9FqqfmDGkZUa5E1f94E0kPsuAVeBrUhjvH92W8TrsrReIONvB6DgocvgcqMoI/y/RMOlNPKZ7LAyJAa5znLCJoqxi0GmAeLsmt7gl9W+w+FnAwVO4HXtxKmdkCgYBJd/d9T9uqWz9w4xcTos+8gmQQO13PJYyxv9t1Ctf/XOclouufGVTMUHorgiEqctE9iufhmCquLluLh4H+CsAAb4K1P2/BLwpXi2jMHEO3d8ysOuTY9CGpc16+MPUEu+CuwkphbXf9oCSp81OC1ElrMijVip5S44WfLpMOX6RXDg==
743cc6ff-44f9-4e0f-bbbf-5cc210dd1012	a3e9b8c3-d514-4397-bcbc-22bf9aece30f	certificate	MIICmzCCAYMCBgGgFW5GdTANBgkqhkiG9w0BAQsFADARMQ8wDQYDVQQDDAZtYXN0ZXIwHhcNMjYwODE4MTUxMDQzWhcNMzYwODE4MTUxMjIzWjARMQ8wDQYDVQQDDAZtYXN0ZXIwggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIBAQDLV3xtclA6jAVwp5eyrUJn1/s2CcBObj2U3LP9NW8FwXwmU5J/301/KLhQQcGtAarXpsdmighJKZ3Q2ccEp5WChMH/Fu4HkdzQYGpOCzEZ+WBfDfn1hsg+S6AB5baHyVyJyQ7UM4kwkoI9L3wN6KcYC/hhF5i1tClhx+fG7EkmrfAhKPEuMr+RgZT2+lQRUrgdy65OOVrDuL/nu9IPBiGjdF1tiKrHMiKK6fQw9V/ALKLWoFNm2vZECVMQvdNreuzzE6ZMWGUOSPmVYAsvyrFM3aTZbHYRUa1W82uBRg+J0hoQAx9ar4cOGtWhhjtIIDZuF50yOzmJIY1KuCmIwZ4ZAgMBAAEwDQYJKoZIhvcNAQELBQADggEBAI3T8i/naBO6DpA4DEY5n5FK7UYglgI498Hp+jMm9Lqocl9eCvawD9obPLGfGZIqXCNU5ihsIRmcfHb+O/0FylHd7ZOY0pkvYFSeFg9CZDDURj+KYIQ0BZUiVeJV+5gMOogFXfIEQ25hkeSpFVi948QhJEuUXlTootnvwydv0HKHn23KIwFLamKXa17JU3LPEu8uwKKVQ7rpycNXmp58w6NHsF9F+854/LqOX3+BQ+/qYffbIguYrHn960wPSiVLxMOfNwtcsJ26DNthmN7pJpy/dwfLGRZiEJIV2M6yc1TQCfisB7csrJq5NthCld3UJ3HjFUeSX5qGhoDxJgZdxlg=
8157ad31-fcbf-4e38-9de6-35de665c73c8	96303545-e8bc-4d4b-8d7f-0a9537287508	kid	691accf3-97e1-4d59-b400-93bc3c2c7272
668d12af-7ecb-4c1d-b4d8-ae7fadd8a306	96303545-e8bc-4d4b-8d7f-0a9537287508	secret	gYbyCd6E9KwQ25c43epqbTRWSn2eEtIptzgmqk8MlW6uKiVAB2fTXgi6IYbw4nOfUlYFG_-Q73xJS8-FGbZe8U83GpUuvZm6-3l76ITsYSG4vAFVjpbEvOQwno7_p-OyD6VsbQvKUJ1KUgLMK71-QSZ-vI_fqXKkyIssEYds85Q
7e782965-53b5-4304-9eb1-812cdde0b2ec	96303545-e8bc-4d4b-8d7f-0a9537287508	priority	100
b36ee488-d908-481b-8267-f4149b3c868e	96303545-e8bc-4d4b-8d7f-0a9537287508	algorithm	HS512
2435b54c-7061-4ab3-bbb7-142e083579d6	e41ac5b5-4628-4b86-be3b-a54451291419	privateKey	MIIEowIBAAKCAQEAvlbnAs4Pg4hx8y3pOYwm6YQcDAbiAiEFQpndLFDa8grItQ3E9Dwnstd2cvbITNDnj2ELiN2N3UygR0Vf0HzylnDSoI0XXYXUpj+q8WH2qrpufEwTs8W+63CSAJ9odu2/usxJeHynetOKyO7xV/IHwwpQJBHy+DP2sK/TppQ3PZysMinKlbdCAQMLcubhIQNWTgfMyS7xmKlrkdUYRnuOs9rIydvG1N2zacGJgefaopNJLp9X63eEuB4BSlDUu1xvrKIWzzXPZ4V68MDisLTBGeIIge7HUCYC0khZHtSSKsy7u26UCVT1wHIAWlgwJdNo5XlLCCRuePMsUFgNT12uRwIDAQABAoIBAEa7QIl4TaeRctbtfrfV7zfj0hBeFmq4Hp5LUzd+rH45p7Awd7pTCGWbT/cU4gY5s3NCmui3fFp6eS1DCIIPjI5/SqZDCCXG7+j/y+R7hRCYyyoBk2jA2Vvgr0Dv/AAGBbPC6qKNoCcyqWZV9PW7iUrfcDyXNvUpSkkKbdp/Ra/s/V0JS93Lo5aIJ29SxWSi/V/7/I7antZgUz72+u5DEyBgW956YAU7eqmh3I4HOIybC9ga2AFvnNEijGWFvpfCUEVUG9MfS84EfeEX6/RJK9aYt9Q8AOM87undiGAgtuHBYs4A8wByUPBS0H35SVU24/137TPaMvG3PsMhMqEHrSECgYEA+wqHUVEc6cclgs7HaUsnTHBLu4AiejeKgarWoduNc/njrrrP03KycByX9m2Qy4pXh1BAZYtOLXCGxZFKTVBEJtPt34ejKS98l3WnJm/r++8zAQaCoFJ4V7pBLQ5rGYQUgkv/v0kkRi1zqLXQ/bbNtByshPHTNF0Ez6iGeqSKBzkCgYEAwhlqgBbMaE6Y1IT8PyRV03gCiB7yocs2fBWZot5pI4p6qaOCnyXA4utQkhevZH4t61XcGNL+k7avKaRbsWLNW3900Zkm+sKzbiIsn85ysyGYh6abIKD9InSWsfxYKJb9zi5eW/qEDKiLgT1JCd/kysq8IyjNkjKHcrnbZK/j4X8CgYEA7x/WSZTz75Msne8Nb7SQmHUXDmE9diFVo7HxhHe3w9MyF4wGzqkgYz45Whh/pgH+4fuFe7Q4IXxgQ+zjU8WzRTD2EsgGmQKMsVD2iNxvcqkkckObRc+IpjfaQWrMhZ+UUZDG6ZRoIxjEZN3bVvE7++acRn566hP4sz0Z69SzTbECgYAD9C6WM2Cwk0FLuvXEd4IED8LFcRPyNciDWJFLnwo3Ph/nirwjb8pxFOgMQc1B18wpqhMUsl+bNLJ2v7FaeK/EOGFxz5PasdKj4LBWBQeTHJEV2k/4py7g380eDQzirsi2xX0IlJ7R/zDwTgZJ3DS16NFSSgd9/eeCb8THVUnoEwKBgBojRNwm1OAw76qVQdG99waoHLXeorG1Wriwshe2B3N4S389d953Hquc0J/2IBCMHs/wORs8lxNcRy6Aaxl418Y3Qo49cGcfiKYB/2Bt/F0SeUjD2+JsRSw+qV1S9HJcTcidRjLNHTSwy9q6uATYRThWH1DCTfW0FvjXvwDxJFpk
8b4f3347-53d0-40b8-a063-42b20721add0	e41ac5b5-4628-4b86-be3b-a54451291419	algorithm	RSA-OAEP
94f61b3f-947b-49d8-a9a4-f031da9b2f0d	e41ac5b5-4628-4b86-be3b-a54451291419	keyUse	ENC
73e7b7e1-1da0-4a97-aa77-b5de7e173124	e41ac5b5-4628-4b86-be3b-a54451291419	priority	100
aa249f53-59b4-400e-8020-17d2b482c033	e41ac5b5-4628-4b86-be3b-a54451291419	certificate	MIICmTCCAYECBgGgFW5btzANBgkqhkiG9w0BAQsFADAQMQ4wDAYDVQQDDAVibGNrczAeFw0yNjA4MTgxNTEwNDlaFw0zNjA4MTgxNTEyMjlaMBAxDjAMBgNVBAMMBWJsY2tzMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAvlbnAs4Pg4hx8y3pOYwm6YQcDAbiAiEFQpndLFDa8grItQ3E9Dwnstd2cvbITNDnj2ELiN2N3UygR0Vf0HzylnDSoI0XXYXUpj+q8WH2qrpufEwTs8W+63CSAJ9odu2/usxJeHynetOKyO7xV/IHwwpQJBHy+DP2sK/TppQ3PZysMinKlbdCAQMLcubhIQNWTgfMyS7xmKlrkdUYRnuOs9rIydvG1N2zacGJgefaopNJLp9X63eEuB4BSlDUu1xvrKIWzzXPZ4V68MDisLTBGeIIge7HUCYC0khZHtSSKsy7u26UCVT1wHIAWlgwJdNo5XlLCCRuePMsUFgNT12uRwIDAQABMA0GCSqGSIb3DQEBCwUAA4IBAQCe2Z5JKYnNYDD2gzmjAOElTA3uIPlzA1ZP+ITgWfV6exPR4nsgDpgA3TQphaCoqgLgS+7+wfWBHJ33SB2J0N80nfkoF9GFHLhmd5kCELBHiN+VqO6vEULTbdzyz6Mh3bAIPQEVCBvE6e7hev0udd2HQhYj/Ab6jGgTfMR+GdXn30SvWnLnzzdXQmt9mgSDgOJL9REbnZLCOPHlbdZo49JGYded8/oITmXWs4FrRVjC0xZ1uPZzfbPblj7pauw9tNpTDTQFySlbx10jVuHn8/6F0QGoOI8mJNvzwTgLhkqve1xdTa/jt9a3+4hHzWShdNFuzs3k1gt8UUAUWpPkLojc
c09ec64d-af5c-401d-9246-b0bae443cff8	5d2c6d95-8b7e-4d9b-a748-108e3766c104	priority	100
6a315cac-4334-4357-85ff-5e0305a893f1	5d2c6d95-8b7e-4d9b-a748-108e3766c104	kid	9ae37e54-7730-493d-8b3a-7489355aa5af
17134bc3-df6f-4ddf-a260-92c2a1cfe568	5d2c6d95-8b7e-4d9b-a748-108e3766c104	secret	3R3st-8VrB8_FuoH_U5gLQ
05dd1355-2d74-49e1-aeac-3d077f87f032	853e07d7-3316-48e5-af23-67b2bde1eb69	certificate	MIICmTCCAYECBgGgFW5bLDANBgkqhkiG9w0BAQsFADAQMQ4wDAYDVQQDDAVibGNrczAeFw0yNjA4MTgxNTEwNDhaFw0zNjA4MTgxNTEyMjhaMBAxDjAMBgNVBAMMBWJsY2tzMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEArkq+nCl/2LSB1PZFMUz15Z1p7R1puDGvRAXmF9lxLf1SuFoVYfLPEJH5bblin/dsRYLlNt9tqD3pIVpMT7fI/PGNF63NPIkUTxptSFBWRNAIB5DuyEeRGd2/NjOHGKkn5Snm+gDpiCnJluFOxxFZ3x0DtdM2KpTB7lQ3L+PXuwLug+jawnxUJ9Y/FLUOA3LPNusFnSOTx44Oo4Fgt61WFEL4A+Eua29ZBg3nNo7e2EUGbQvnOm+58PWH+/Y2iNOjj5uwQc5Hr0JpG//8bvRJeK/AFMs/gHKISqqxZeGW5mjFD63nGZ92nz3u1ByxSEW5ciZn2Poxm9dMkvPpujQyjQIDAQABMA0GCSqGSIb3DQEBCwUAA4IBAQCBSMx05N2cUP/Qjg9rtXyhu9JIujH/FX26kcvdNDR4URmjsQ9fej4vOKyKPJaecp80vybxdVHfgJe3P/VwRB2W+jSHmigQZrggPG1OHDGJ8TyqZS+uogc4ds72q5BWg8W0bxcJ4ot2VsmLceEGufClReno/qePAIibSlr2xYHJRSzQ6QtKlLS55Pmvquzu0CABTWi64Q0KnrmGpBbrKHs2ClRHhfMUSy4H4CA+OTFnx05zPah+TSl4WYoXhom/XhKMa0lkjpr2q9S4uyzjV9EwD14we+HR+gU3qpKPPBI/da2lAiyMmhqhamKqvI/3VWNSzYKD1laTadN9QeLFYYb8
24e9f7d0-4fd9-4d39-93da-8cce9eda8474	853e07d7-3316-48e5-af23-67b2bde1eb69	privateKey	MIIEpAIBAAKCAQEArkq+nCl/2LSB1PZFMUz15Z1p7R1puDGvRAXmF9lxLf1SuFoVYfLPEJH5bblin/dsRYLlNt9tqD3pIVpMT7fI/PGNF63NPIkUTxptSFBWRNAIB5DuyEeRGd2/NjOHGKkn5Snm+gDpiCnJluFOxxFZ3x0DtdM2KpTB7lQ3L+PXuwLug+jawnxUJ9Y/FLUOA3LPNusFnSOTx44Oo4Fgt61WFEL4A+Eua29ZBg3nNo7e2EUGbQvnOm+58PWH+/Y2iNOjj5uwQc5Hr0JpG//8bvRJeK/AFMs/gHKISqqxZeGW5mjFD63nGZ92nz3u1ByxSEW5ciZn2Poxm9dMkvPpujQyjQIDAQABAoIBADmhqIaNqGMZSOcI6ddD+flLhFeuBqOr9ibZhnxzX5vT7JLd4r0pIzP4+M/B4a1AjLItdqqe1a0wj5KCP8KKZHDTVJK0Wy19rFP9yo4DVotZeJY74+Eg3Qd/DfeXsT/Dy1fY87HONGpcWvbDmJ91itCeUPhCF2KcHsY2Xas9vTtuUB4GKVwtw8jz5/taW16sDXhUK6QNSp9kteJIvXLj/7rUG1HJTkxLaDvJrLYDuwhV5StmBrDOsH5JaDLGBe0IF73XitYUucMVbfuEbYrI8ijVlJQuMcsRY2ZaS5bgbiaUZDry4s0gTERYIe/DvpSDh4+fCcu+3h02fssAf504qscCgYEA5GoCEK4kUBcQybsAZ4P6PJHPVKzhTOWrhMxC33kRl3L5iJoYlEluDFCJOvIdU1G/wZmuJr097hNWo9XyM2HbMYzka/tOJOLoFE7S7p9lMIpw4RVPFI1lLjWtI20wynmoB8X9tKJ3Uy9iNKnf9/Ql9ldF1avznCVuyAgGBoRZ9kcCgYEAw1dqfD/czbvNTBttiaG+BYHL7BjMCRpBB5ruDzodMXygUHg0xoIfHDOMqiUG2koyZILnT45QOtEC2wC8d/knBBs8p4d8F3u+GYLcD7FGlonAwmCQPqmnbVo/3oMwf/saQ0avsrFWCk1vgJaUqHTH1z6wJLRi7JKkCHY3k9cTtosCgYBe4u7SsRTitIJD20xStE/Kw6PGgD7j6/DxrM0G+stlB91DcwhM6agus3Ieq5+lEiu/qDDhZPIKKbxvORxxXfBpyCbH+NDAoAZbEVesy0iE/q3fwzNjzU1AAgpX0i9XnWxBNm2rkWZShzebuwoQfjsa96xKFDGSJza7ICIoqOiaVwKBgQC7mcxun3aTLvWvTfgY4fj4mPsbN4VciJZDk4tlnE5FJIdiQM+OhZETKH7DOOQn6HIVDZLQWMC8e9beNQrLvcC2tOG/kuKeOv0Kyx5FA9/i21EAXHSreYuN/cqxDBUcFC/YxJ4gYydapZucRwFl9yGlmlLYLVWEFiDq733YwgnwmQKBgQDfAk2gip0/3eHA4GSiz1Tu/q08sD5Er0jDpXAMYjtLNJDplxRffpIlWNmD8SM7l3v3uC3pCVcdozqVe0eyFMcaaYAIEF3HSaVbuh6WO6nKHnGElNWb98QV26gQ5YBh9XLfx79gbNoR3uvpT7lNWexuRx4L6ZmMH3Hwfz9PMhXwtA==
106dd191-1aae-4461-9bee-e0afa1471927	853e07d7-3316-48e5-af23-67b2bde1eb69	keyUse	SIG
e90d3686-faa5-49b1-9d2c-2f45118e2202	853e07d7-3316-48e5-af23-67b2bde1eb69	priority	100
a6bf2be2-a93c-4007-9ea8-a08bde2911b9	5258c800-3d6c-41bd-a127-a2ffb3a7b205	priority	100
96200798-1f7c-4ecb-aeaf-97f8f6dbb3b1	5258c800-3d6c-41bd-a127-a2ffb3a7b205	algorithm	HS512
1cc449eb-8663-401c-91b3-df462f1c4ce1	5258c800-3d6c-41bd-a127-a2ffb3a7b205	secret	GpQKrA2l-rV7lQ2Iccn7SjhqyqlfJGylluHTWtEQPM978T3vVHgcEJTTQBo3qSyrbjqAP3BYCpkN-ddMm9b-Dn3sAXLV8K3jQ7TV1b843tz_3yUHeRG3jQ4sXv7mItNGZopffhSGpjx2gpR_yV5Mz4oHyEkEnDWAPv1myENnmo4
46aca956-0852-485c-92bf-53878f4b937d	5258c800-3d6c-41bd-a127-a2ffb3a7b205	kid	81e50bad-853a-4c7f-b781-0145e6156af8
79cd3fb0-0604-404f-9f94-db07f65addc8	6d379ab9-2307-4468-b0de-509ef0bcf11f	allowed-protocol-mapper-types	saml-user-property-mapper
51adb02f-3115-4a72-a9d4-0c6513296727	6d379ab9-2307-4468-b0de-509ef0bcf11f	allowed-protocol-mapper-types	oidc-full-name-mapper
7f7f71fe-e207-4b56-836f-cfb83d1951c4	6d379ab9-2307-4468-b0de-509ef0bcf11f	allowed-protocol-mapper-types	oidc-usermodel-property-mapper
045e440e-5bab-4349-ac6d-16ff2fe27ea1	6d379ab9-2307-4468-b0de-509ef0bcf11f	allowed-protocol-mapper-types	saml-role-list-mapper
df2a5830-ce14-408e-ad55-447cf2248ae5	6d379ab9-2307-4468-b0de-509ef0bcf11f	allowed-protocol-mapper-types	oidc-usermodel-attribute-mapper
9d8dde0f-9f21-4824-b279-6aa2e47325d8	6d379ab9-2307-4468-b0de-509ef0bcf11f	allowed-protocol-mapper-types	oidc-sha256-pairwise-sub-mapper
464580f1-959d-484b-b746-df2c429eca86	6d379ab9-2307-4468-b0de-509ef0bcf11f	allowed-protocol-mapper-types	saml-user-attribute-mapper
cdb6957c-33ce-4ec2-9ee4-3197b6f2c71f	6d379ab9-2307-4468-b0de-509ef0bcf11f	allowed-protocol-mapper-types	oidc-address-mapper
33f9dfad-3f30-4f38-b887-c7d8840461b8	2f6e3980-3c8b-44b0-aa45-5ce246c660f0	client-uris-must-match	true
7403f140-2a7c-4753-8d89-e9e997f00881	2f6e3980-3c8b-44b0-aa45-5ce246c660f0	host-sending-registration-request-must-match	true
79f36f6d-8925-4120-b8a7-60d5da22d93a	26378609-132e-4aee-8985-0e6c39273085	max-clients	200
38482081-15cd-4033-9cb0-7213424eb9ca	8adce10e-5e4c-44a6-8a41-087feb85c369	allow-default-scopes	true
b6df66a0-a308-4f88-a76c-ffe051d08f84	9ef0e8e7-1232-4c2a-97fb-cbbfd6b89620	allowed-protocol-mapper-types	oidc-usermodel-attribute-mapper
821fed58-517b-49db-8959-2bff80baa340	9ef0e8e7-1232-4c2a-97fb-cbbfd6b89620	allowed-protocol-mapper-types	oidc-address-mapper
3d173ab5-6ac5-4fbe-a969-7b432272e232	9ef0e8e7-1232-4c2a-97fb-cbbfd6b89620	allowed-protocol-mapper-types	oidc-full-name-mapper
6dd66248-a7b3-4675-9552-ff4b6012ccbb	9ef0e8e7-1232-4c2a-97fb-cbbfd6b89620	allowed-protocol-mapper-types	saml-user-property-mapper
593b4da7-47b1-433b-b7da-92afca68e69b	9ef0e8e7-1232-4c2a-97fb-cbbfd6b89620	allowed-protocol-mapper-types	saml-user-attribute-mapper
14e0fc35-2e76-4be6-a733-fc86fff24090	9ef0e8e7-1232-4c2a-97fb-cbbfd6b89620	allowed-protocol-mapper-types	oidc-usermodel-property-mapper
619ce837-6418-48a2-b89b-e482da51815f	9ef0e8e7-1232-4c2a-97fb-cbbfd6b89620	allowed-protocol-mapper-types	oidc-sha256-pairwise-sub-mapper
4b122298-2ad7-4e69-bc6f-211a2d095b7b	9ef0e8e7-1232-4c2a-97fb-cbbfd6b89620	allowed-protocol-mapper-types	saml-role-list-mapper
381ca1ad-f322-4e82-a0ca-78ef1c3d955a	0d49cbfc-2653-433d-8106-b91f857635b5	allow-default-scopes	true
\.


ALTER TABLE public.component_config ENABLE TRIGGER ALL;

--
-- Data for Name: keycloak_role; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.keycloak_role DISABLE TRIGGER ALL;

COPY public.keycloak_role (id, client_realm_constraint, client_role, description, name, realm_id, client, realm) FROM stdin;
504b5f1b-b8e4-40c6-a3dc-9f1bc0f187b3	c98e4221-f981-4c44-9583-8ea686d3acbc	f	${role_default-roles}	default-roles-master	c98e4221-f981-4c44-9583-8ea686d3acbc	\N	\N
045ed76c-6d1f-47c1-877d-2e400d160205	c98e4221-f981-4c44-9583-8ea686d3acbc	f	${role_admin}	admin	c98e4221-f981-4c44-9583-8ea686d3acbc	\N	\N
e8aaf9d1-5c89-47b6-b7c3-dd0aaf2286ce	c98e4221-f981-4c44-9583-8ea686d3acbc	f	${role_create-realm}	create-realm	c98e4221-f981-4c44-9583-8ea686d3acbc	\N	\N
e08072db-8bc7-4ac1-b6bc-a587daedc2f4	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_create-client}	create-client	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
5fd6d0f7-6e6c-4442-be60-c0159c33c984	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_view-realm}	view-realm	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
9b95236d-06a2-4db5-b66a-dee98a0afa43	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_view-users}	view-users	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
50906bb9-11d9-44d1-bf55-2aacd5842eae	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_view-clients}	view-clients	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
ad89c9ab-a5cf-4f2c-88c6-71e8c7aa0ba5	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_view-events}	view-events	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
89935216-8214-40c3-8675-4f13e9ce3f95	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_view-identity-providers}	view-identity-providers	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
399d5032-1e76-46e0-911b-41d875761e0f	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_view-authorization}	view-authorization	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
ce08f89a-6e6c-4ae7-a319-6c60bd811473	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_manage-realm}	manage-realm	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
06b80e55-1bc1-4771-ba96-bdfed22293b9	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_manage-users}	manage-users	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
533993f8-d637-4f96-9705-2f771ade319d	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_manage-clients}	manage-clients	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
6fb2f37d-999b-4f6e-8f7b-700a6503d897	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_manage-events}	manage-events	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
ff054b63-03ee-4b1e-ad99-e289c2d3ef33	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_manage-identity-providers}	manage-identity-providers	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
7cffaffc-2b45-4c35-a019-15b93448b374	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_manage-authorization}	manage-authorization	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
e4483906-13f7-4964-bf28-755b52625f6d	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_query-users}	query-users	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
94747dd8-ad3d-4d80-b359-23517af0b789	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_query-clients}	query-clients	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
05859f4a-4e53-48a6-9ab4-5283aea33617	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_query-realms}	query-realms	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
57015db3-e50d-4bd5-b16b-161de4698022	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_query-groups}	query-groups	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
8a622541-e238-4dbf-b06c-ee94aae8178d	eb6d8340-1a51-4421-84a5-da93d0df6a38	t	${role_view-profile}	view-profile	c98e4221-f981-4c44-9583-8ea686d3acbc	eb6d8340-1a51-4421-84a5-da93d0df6a38	\N
10693d29-50b0-47ae-aa7a-a9d7ace19a9c	eb6d8340-1a51-4421-84a5-da93d0df6a38	t	${role_manage-account}	manage-account	c98e4221-f981-4c44-9583-8ea686d3acbc	eb6d8340-1a51-4421-84a5-da93d0df6a38	\N
172c1324-f00f-4585-98b5-4abfc09de421	eb6d8340-1a51-4421-84a5-da93d0df6a38	t	${role_manage-account-links}	manage-account-links	c98e4221-f981-4c44-9583-8ea686d3acbc	eb6d8340-1a51-4421-84a5-da93d0df6a38	\N
0f58a355-1d3d-455a-a614-2539b4f3f818	eb6d8340-1a51-4421-84a5-da93d0df6a38	t	${role_view-applications}	view-applications	c98e4221-f981-4c44-9583-8ea686d3acbc	eb6d8340-1a51-4421-84a5-da93d0df6a38	\N
015f3659-763c-4d16-92cf-cde8fb9175fe	eb6d8340-1a51-4421-84a5-da93d0df6a38	t	${role_view-consent}	view-consent	c98e4221-f981-4c44-9583-8ea686d3acbc	eb6d8340-1a51-4421-84a5-da93d0df6a38	\N
5401bed9-823d-42f4-8573-fd648a345165	eb6d8340-1a51-4421-84a5-da93d0df6a38	t	${role_manage-consent}	manage-consent	c98e4221-f981-4c44-9583-8ea686d3acbc	eb6d8340-1a51-4421-84a5-da93d0df6a38	\N
2c9faf28-2720-439a-a422-a18041c78404	eb6d8340-1a51-4421-84a5-da93d0df6a38	t	${role_view-groups}	view-groups	c98e4221-f981-4c44-9583-8ea686d3acbc	eb6d8340-1a51-4421-84a5-da93d0df6a38	\N
7672d43b-82f9-4104-965a-dd8d4c496522	eb6d8340-1a51-4421-84a5-da93d0df6a38	t	${role_delete-account}	delete-account	c98e4221-f981-4c44-9583-8ea686d3acbc	eb6d8340-1a51-4421-84a5-da93d0df6a38	\N
342dc5be-d006-4307-9205-1d8c8f46c645	edd1ce3b-1769-411f-9c34-7c6a35793bc0	t	${role_read-token}	read-token	c98e4221-f981-4c44-9583-8ea686d3acbc	edd1ce3b-1769-411f-9c34-7c6a35793bc0	\N
253eab70-c731-4386-b628-d1b0becfb2ba	a648e07c-648d-4524-a9aa-e137126e08f6	t	${role_impersonation}	impersonation	c98e4221-f981-4c44-9583-8ea686d3acbc	a648e07c-648d-4524-a9aa-e137126e08f6	\N
26cdb7e7-b1d0-4179-a1bf-ce421e21c68a	c98e4221-f981-4c44-9583-8ea686d3acbc	f	${role_offline-access}	offline_access	c98e4221-f981-4c44-9583-8ea686d3acbc	\N	\N
13163a2c-a374-4eab-a4c6-644cc3275886	c98e4221-f981-4c44-9583-8ea686d3acbc	f	${role_uma_authorization}	uma_authorization	c98e4221-f981-4c44-9583-8ea686d3acbc	\N	\N
26524c76-16af-4d26-b6cc-ef6702a93faa	blcks	f	${role_default-roles}	default-roles-blcks	blcks	\N	\N
385e87a6-e609-4249-afeb-8022e5e2d47a	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_create-client}	create-client	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
54f6c3f9-0f33-4ff0-908a-9266136b3e24	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_view-realm}	view-realm	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
548c21f0-b9e1-4d2f-b3f6-c12c92a96683	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_view-users}	view-users	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
a4b866e1-ca81-4d76-8ae3-a61ed9710ace	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_view-clients}	view-clients	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
49cbdf8b-2f6b-412b-824f-ab233dcfd636	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_view-events}	view-events	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
9f928171-338e-464d-bf46-aef1b5128dd7	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_view-identity-providers}	view-identity-providers	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
a0e6f8f8-8acf-45c0-a948-6533a3262842	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_view-authorization}	view-authorization	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
36ee05b9-1f13-4afe-8404-7a84cbbf8764	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_manage-realm}	manage-realm	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
4c2e9ca9-4a20-4fa7-a8bf-a486fa74d766	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_manage-users}	manage-users	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
41b055c0-2ce7-4619-a1ba-eefba8921d64	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_manage-clients}	manage-clients	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
65a973f8-9476-4d42-a0b4-015744fd550e	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_manage-events}	manage-events	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
bfbc9766-dced-4aab-85e5-e23216033fb7	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_manage-identity-providers}	manage-identity-providers	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
9ecfa20b-c640-4daf-9f31-83dbe87d2da8	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_manage-authorization}	manage-authorization	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
e4609bf8-95f4-4266-bd21-97dc52c19cbb	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_query-users}	query-users	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
902a7ab7-cace-4be7-b0cd-e5d829b5fec4	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_query-clients}	query-clients	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
fb675ccb-cfb3-4ef4-bab2-dea2bc1a4fc3	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_query-realms}	query-realms	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
d8ba9df2-5993-4fa5-8c64-256dc26cae16	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_query-groups}	query-groups	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
d18207e7-0f53-4e9d-84c3-3a52aeaef115	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_realm-admin}	realm-admin	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
862d8de1-0d2d-44d0-b1b9-cbe5893063d9	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_create-client}	create-client	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
fcf13f1f-a6d2-43ec-9768-e017b80d6ff4	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_view-realm}	view-realm	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
68c6d26b-b035-4f52-88c4-b207182031d4	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_view-users}	view-users	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
07268c94-ba01-4c5d-a8d0-f009a49da943	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_view-clients}	view-clients	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
2bae527f-a3a4-43a9-a3f1-cc8a5bc05e01	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_view-events}	view-events	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
5ff54b62-f848-4cda-9b17-bd4857ac5661	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_view-identity-providers}	view-identity-providers	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
cbf466ad-9e4b-461d-9daa-e68d7c39bc47	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_view-authorization}	view-authorization	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
25a28a97-c5d0-4af3-bba7-1c4bce799d55	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_manage-realm}	manage-realm	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
9fdd35c6-db83-4a5d-8030-e272c3911e1a	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_manage-users}	manage-users	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
e5a4ce01-ce05-4639-aee7-67693ae814c7	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_manage-clients}	manage-clients	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
335f8b14-f68c-48ad-8be5-270b189772bb	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_manage-events}	manage-events	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
617fafac-a928-49dd-8c1c-28ddbb3925ad	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_manage-identity-providers}	manage-identity-providers	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
fd92725d-57f3-4918-ad6a-9d2bcf3cb775	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_manage-authorization}	manage-authorization	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
a9d692c4-92b7-4b98-92cc-3494332762f2	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_query-users}	query-users	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
4d607c10-2259-4118-90fd-6c0de83be1fe	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_query-clients}	query-clients	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
7dd79d66-16a0-492a-9c6e-c63c1819831a	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_query-realms}	query-realms	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
040206b3-2385-49d2-83f4-4db27cd81642	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_query-groups}	query-groups	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
bc6373fb-08eb-43f7-9969-2b7836b9367b	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	t	${role_view-profile}	view-profile	blcks	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	\N
702cf409-a77c-4e44-aae3-67150430267a	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	t	${role_manage-account}	manage-account	blcks	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	\N
acdbd782-7a0f-4ebf-b07a-6b6d427f37d5	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	t	${role_manage-account-links}	manage-account-links	blcks	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	\N
748a3e13-4763-4df2-b3b4-018a5d04aae7	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	t	${role_view-applications}	view-applications	blcks	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	\N
e505203a-b14b-47e0-9332-607393c2dc79	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	t	${role_view-consent}	view-consent	blcks	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	\N
84b09a14-210a-4da0-9eba-7de82fee17d3	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	t	${role_manage-consent}	manage-consent	blcks	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	\N
e7b880c0-fa3e-4e67-920d-fe1282ca1599	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	t	${role_view-groups}	view-groups	blcks	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	\N
6cb53cfa-71d6-426e-b6d5-54bb49b69ea8	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	t	${role_delete-account}	delete-account	blcks	fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	\N
da6cc390-09f7-4d2e-8ccd-8b7d9bfe3c64	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	t	${role_impersonation}	impersonation	c98e4221-f981-4c44-9583-8ea686d3acbc	00fd5fce-7b83-4059-bb1a-ff19f1ade7ae	\N
97778e49-86b1-4de8-a297-c9fd52f83896	85e9f191-0d60-4ab2-9721-f499ba891837	t	${role_impersonation}	impersonation	blcks	85e9f191-0d60-4ab2-9721-f499ba891837	\N
0d89c077-98b8-4807-8523-c9e29691270e	44ff86ca-1374-48aa-833a-d251ba246e37	t	${role_read-token}	read-token	blcks	44ff86ca-1374-48aa-833a-d251ba246e37	\N
8612d14b-4ec2-4ba2-8088-60a00f0860d8	blcks	f	${role_offline-access}	offline_access	blcks	\N	\N
3aed4d6b-2a0a-40eb-8f2a-8d12ce99483e	blcks	f	${role_uma_authorization}	uma_authorization	blcks	\N	\N
\.


ALTER TABLE public.keycloak_role ENABLE TRIGGER ALL;

--
-- Data for Name: composite_role; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.composite_role DISABLE TRIGGER ALL;

COPY public.composite_role (composite, child_role) FROM stdin;
045ed76c-6d1f-47c1-877d-2e400d160205	e8aaf9d1-5c89-47b6-b7c3-dd0aaf2286ce
045ed76c-6d1f-47c1-877d-2e400d160205	e08072db-8bc7-4ac1-b6bc-a587daedc2f4
045ed76c-6d1f-47c1-877d-2e400d160205	5fd6d0f7-6e6c-4442-be60-c0159c33c984
045ed76c-6d1f-47c1-877d-2e400d160205	9b95236d-06a2-4db5-b66a-dee98a0afa43
045ed76c-6d1f-47c1-877d-2e400d160205	50906bb9-11d9-44d1-bf55-2aacd5842eae
045ed76c-6d1f-47c1-877d-2e400d160205	ad89c9ab-a5cf-4f2c-88c6-71e8c7aa0ba5
045ed76c-6d1f-47c1-877d-2e400d160205	89935216-8214-40c3-8675-4f13e9ce3f95
045ed76c-6d1f-47c1-877d-2e400d160205	399d5032-1e76-46e0-911b-41d875761e0f
045ed76c-6d1f-47c1-877d-2e400d160205	ce08f89a-6e6c-4ae7-a319-6c60bd811473
045ed76c-6d1f-47c1-877d-2e400d160205	06b80e55-1bc1-4771-ba96-bdfed22293b9
045ed76c-6d1f-47c1-877d-2e400d160205	533993f8-d637-4f96-9705-2f771ade319d
045ed76c-6d1f-47c1-877d-2e400d160205	6fb2f37d-999b-4f6e-8f7b-700a6503d897
045ed76c-6d1f-47c1-877d-2e400d160205	ff054b63-03ee-4b1e-ad99-e289c2d3ef33
045ed76c-6d1f-47c1-877d-2e400d160205	7cffaffc-2b45-4c35-a019-15b93448b374
045ed76c-6d1f-47c1-877d-2e400d160205	e4483906-13f7-4964-bf28-755b52625f6d
045ed76c-6d1f-47c1-877d-2e400d160205	94747dd8-ad3d-4d80-b359-23517af0b789
045ed76c-6d1f-47c1-877d-2e400d160205	05859f4a-4e53-48a6-9ab4-5283aea33617
045ed76c-6d1f-47c1-877d-2e400d160205	57015db3-e50d-4bd5-b16b-161de4698022
504b5f1b-b8e4-40c6-a3dc-9f1bc0f187b3	8a622541-e238-4dbf-b06c-ee94aae8178d
50906bb9-11d9-44d1-bf55-2aacd5842eae	94747dd8-ad3d-4d80-b359-23517af0b789
9b95236d-06a2-4db5-b66a-dee98a0afa43	e4483906-13f7-4964-bf28-755b52625f6d
9b95236d-06a2-4db5-b66a-dee98a0afa43	57015db3-e50d-4bd5-b16b-161de4698022
504b5f1b-b8e4-40c6-a3dc-9f1bc0f187b3	10693d29-50b0-47ae-aa7a-a9d7ace19a9c
10693d29-50b0-47ae-aa7a-a9d7ace19a9c	172c1324-f00f-4585-98b5-4abfc09de421
5401bed9-823d-42f4-8573-fd648a345165	015f3659-763c-4d16-92cf-cde8fb9175fe
045ed76c-6d1f-47c1-877d-2e400d160205	253eab70-c731-4386-b628-d1b0becfb2ba
504b5f1b-b8e4-40c6-a3dc-9f1bc0f187b3	26cdb7e7-b1d0-4179-a1bf-ce421e21c68a
504b5f1b-b8e4-40c6-a3dc-9f1bc0f187b3	13163a2c-a374-4eab-a4c6-644cc3275886
045ed76c-6d1f-47c1-877d-2e400d160205	385e87a6-e609-4249-afeb-8022e5e2d47a
045ed76c-6d1f-47c1-877d-2e400d160205	54f6c3f9-0f33-4ff0-908a-9266136b3e24
045ed76c-6d1f-47c1-877d-2e400d160205	548c21f0-b9e1-4d2f-b3f6-c12c92a96683
045ed76c-6d1f-47c1-877d-2e400d160205	a4b866e1-ca81-4d76-8ae3-a61ed9710ace
045ed76c-6d1f-47c1-877d-2e400d160205	49cbdf8b-2f6b-412b-824f-ab233dcfd636
045ed76c-6d1f-47c1-877d-2e400d160205	9f928171-338e-464d-bf46-aef1b5128dd7
045ed76c-6d1f-47c1-877d-2e400d160205	a0e6f8f8-8acf-45c0-a948-6533a3262842
045ed76c-6d1f-47c1-877d-2e400d160205	36ee05b9-1f13-4afe-8404-7a84cbbf8764
045ed76c-6d1f-47c1-877d-2e400d160205	4c2e9ca9-4a20-4fa7-a8bf-a486fa74d766
045ed76c-6d1f-47c1-877d-2e400d160205	41b055c0-2ce7-4619-a1ba-eefba8921d64
045ed76c-6d1f-47c1-877d-2e400d160205	65a973f8-9476-4d42-a0b4-015744fd550e
045ed76c-6d1f-47c1-877d-2e400d160205	bfbc9766-dced-4aab-85e5-e23216033fb7
045ed76c-6d1f-47c1-877d-2e400d160205	9ecfa20b-c640-4daf-9f31-83dbe87d2da8
045ed76c-6d1f-47c1-877d-2e400d160205	e4609bf8-95f4-4266-bd21-97dc52c19cbb
045ed76c-6d1f-47c1-877d-2e400d160205	902a7ab7-cace-4be7-b0cd-e5d829b5fec4
045ed76c-6d1f-47c1-877d-2e400d160205	fb675ccb-cfb3-4ef4-bab2-dea2bc1a4fc3
045ed76c-6d1f-47c1-877d-2e400d160205	d8ba9df2-5993-4fa5-8c64-256dc26cae16
548c21f0-b9e1-4d2f-b3f6-c12c92a96683	d8ba9df2-5993-4fa5-8c64-256dc26cae16
548c21f0-b9e1-4d2f-b3f6-c12c92a96683	e4609bf8-95f4-4266-bd21-97dc52c19cbb
a4b866e1-ca81-4d76-8ae3-a61ed9710ace	902a7ab7-cace-4be7-b0cd-e5d829b5fec4
d18207e7-0f53-4e9d-84c3-3a52aeaef115	862d8de1-0d2d-44d0-b1b9-cbe5893063d9
d18207e7-0f53-4e9d-84c3-3a52aeaef115	fcf13f1f-a6d2-43ec-9768-e017b80d6ff4
d18207e7-0f53-4e9d-84c3-3a52aeaef115	68c6d26b-b035-4f52-88c4-b207182031d4
d18207e7-0f53-4e9d-84c3-3a52aeaef115	07268c94-ba01-4c5d-a8d0-f009a49da943
d18207e7-0f53-4e9d-84c3-3a52aeaef115	2bae527f-a3a4-43a9-a3f1-cc8a5bc05e01
d18207e7-0f53-4e9d-84c3-3a52aeaef115	5ff54b62-f848-4cda-9b17-bd4857ac5661
d18207e7-0f53-4e9d-84c3-3a52aeaef115	cbf466ad-9e4b-461d-9daa-e68d7c39bc47
d18207e7-0f53-4e9d-84c3-3a52aeaef115	25a28a97-c5d0-4af3-bba7-1c4bce799d55
d18207e7-0f53-4e9d-84c3-3a52aeaef115	9fdd35c6-db83-4a5d-8030-e272c3911e1a
d18207e7-0f53-4e9d-84c3-3a52aeaef115	e5a4ce01-ce05-4639-aee7-67693ae814c7
d18207e7-0f53-4e9d-84c3-3a52aeaef115	335f8b14-f68c-48ad-8be5-270b189772bb
d18207e7-0f53-4e9d-84c3-3a52aeaef115	617fafac-a928-49dd-8c1c-28ddbb3925ad
d18207e7-0f53-4e9d-84c3-3a52aeaef115	fd92725d-57f3-4918-ad6a-9d2bcf3cb775
d18207e7-0f53-4e9d-84c3-3a52aeaef115	a9d692c4-92b7-4b98-92cc-3494332762f2
d18207e7-0f53-4e9d-84c3-3a52aeaef115	4d607c10-2259-4118-90fd-6c0de83be1fe
d18207e7-0f53-4e9d-84c3-3a52aeaef115	7dd79d66-16a0-492a-9c6e-c63c1819831a
d18207e7-0f53-4e9d-84c3-3a52aeaef115	040206b3-2385-49d2-83f4-4db27cd81642
07268c94-ba01-4c5d-a8d0-f009a49da943	4d607c10-2259-4118-90fd-6c0de83be1fe
26524c76-16af-4d26-b6cc-ef6702a93faa	bc6373fb-08eb-43f7-9969-2b7836b9367b
68c6d26b-b035-4f52-88c4-b207182031d4	a9d692c4-92b7-4b98-92cc-3494332762f2
68c6d26b-b035-4f52-88c4-b207182031d4	040206b3-2385-49d2-83f4-4db27cd81642
26524c76-16af-4d26-b6cc-ef6702a93faa	702cf409-a77c-4e44-aae3-67150430267a
702cf409-a77c-4e44-aae3-67150430267a	acdbd782-7a0f-4ebf-b07a-6b6d427f37d5
84b09a14-210a-4da0-9eba-7de82fee17d3	e505203a-b14b-47e0-9332-607393c2dc79
045ed76c-6d1f-47c1-877d-2e400d160205	da6cc390-09f7-4d2e-8ccd-8b7d9bfe3c64
d18207e7-0f53-4e9d-84c3-3a52aeaef115	97778e49-86b1-4de8-a297-c9fd52f83896
26524c76-16af-4d26-b6cc-ef6702a93faa	8612d14b-4ec2-4ba2-8088-60a00f0860d8
26524c76-16af-4d26-b6cc-ef6702a93faa	3aed4d6b-2a0a-40eb-8f2a-8d12ce99483e
\.


ALTER TABLE public.composite_role ENABLE TRIGGER ALL;

--
-- Data for Name: user_entity; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_entity DISABLE TRIGGER ALL;

COPY public.user_entity (id, email, email_constraint, email_verified, enabled, federation_link, first_name, last_name, realm_id, username, created_timestamp, service_account_client_link, not_before) FROM stdin;
1eb35882-1e71-4f50-a612-a391c0493be3	\N	643a2cb3-14c2-4291-819f-dde0176709e5	f	t	\N	\N	\N	c98e4221-f981-4c44-9583-8ea686d3acbc	admin	1787065943746	\N	0
e7d1205f-eaa8-426f-b2c0-1aa3e3017ed2	tenant1@blcks.local	tenant1@blcks.local	t	t	\N	tenant1	tenant1	blcks	tenant1@blcks.local	1787066006167	\N	0
\.


ALTER TABLE public.user_entity ENABLE TRIGGER ALL;

--
-- Data for Name: credential; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.credential DISABLE TRIGGER ALL;

COPY public.credential (id, salt, type, user_id, created_date, user_label, secret_data, credential_data, priority, version) FROM stdin;
04bc4460-0ac0-4d13-bc49-f218b99a93be	\N	password	1eb35882-1e71-4f50-a612-a391c0493be3	1787065943843	\N	{"value":"bl4EMsq6qOI/RpxPp0kZFMBKqPJ6drs0Q5hPqWvJXjY=","salt":"WhBEffPae6UUzEewE9qXAQ==","additionalParameters":{}}	{"hashIterations":5,"algorithm":"argon2","additionalParameters":{"hashLength":["32"],"memory":["7168"],"type":["id"],"version":["1.3"],"parallelism":["1"]}}	10	0
b4f56309-194a-4fb8-91e7-d0a33fc92027	\N	password	e7d1205f-eaa8-426f-b2c0-1aa3e3017ed2	1787066006186	\N	{"value":"D0qdXf13YQWnwODqmjTFEUAhqy1ZdpfwbPrDOxP6/W4=","salt":"1RbBCbEnVdmXzUj2npSorw==","additionalParameters":{}}	{"hashIterations":5,"algorithm":"argon2","additionalParameters":{"hashLength":["32"],"memory":["7168"],"type":["id"],"version":["1.3"],"parallelism":["1"]}}	10	0
\.


ALTER TABLE public.credential ENABLE TRIGGER ALL;

--
-- Data for Name: databasechangelog; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.databasechangelog DISABLE TRIGGER ALL;

COPY public.databasechangelog (id, author, filename, dateexecuted, orderexecuted, exectype, md5sum, description, comments, tag, liquibase, contexts, labels, deployment_id) FROM stdin;
1.0.0.Final-KEYCLOAK-5461	sthorger@redhat.com	META-INF/jpa-changelog-1.0.0.Final.xml	2026-08-18 15:12:17.403339	1	EXECUTED	9:6f1016664e21e16d26517a4418f5e3df	createTable tableName=APPLICATION_DEFAULT_ROLES; createTable tableName=CLIENT; createTable tableName=CLIENT_SESSION; createTable tableName=CLIENT_SESSION_ROLE; createTable tableName=COMPOSITE_ROLE; createTable tableName=CREDENTIAL; createTable tab...		\N	4.33.0	\N	\N	7065933840
1.0.0.Final-KEYCLOAK-5461	sthorger@redhat.com	META-INF/db2-jpa-changelog-1.0.0.Final.xml	2026-08-18 15:12:17.426897	2	MARK_RAN	9:828775b1596a07d1200ba1d49e5e3941	createTable tableName=APPLICATION_DEFAULT_ROLES; createTable tableName=CLIENT; createTable tableName=CLIENT_SESSION; createTable tableName=CLIENT_SESSION_ROLE; createTable tableName=COMPOSITE_ROLE; createTable tableName=CREDENTIAL; createTable tab...		\N	4.33.0	\N	\N	7065933840
1.1.0.Beta1	sthorger@redhat.com	META-INF/jpa-changelog-1.1.0.Beta1.xml	2026-08-18 15:12:17.460679	3	EXECUTED	9:5f090e44a7d595883c1fb61f4b41fd38	delete tableName=CLIENT_SESSION_ROLE; delete tableName=CLIENT_SESSION; delete tableName=USER_SESSION; createTable tableName=CLIENT_ATTRIBUTES; createTable tableName=CLIENT_SESSION_NOTE; createTable tableName=APP_NODE_REGISTRATIONS; addColumn table...		\N	4.33.0	\N	\N	7065933840
1.1.0.Final	sthorger@redhat.com	META-INF/jpa-changelog-1.1.0.Final.xml	2026-08-18 15:12:17.466201	4	EXECUTED	9:c07e577387a3d2c04d1adc9aaad8730e	renameColumn newColumnName=EVENT_TIME, oldColumnName=TIME, tableName=EVENT_ENTITY		\N	4.33.0	\N	\N	7065933840
1.2.0.Beta1	psilva@redhat.com	META-INF/jpa-changelog-1.2.0.Beta1.xml	2026-08-18 15:12:17.556433	5	EXECUTED	9:b68ce996c655922dbcd2fe6b6ae72686	delete tableName=CLIENT_SESSION_ROLE; delete tableName=CLIENT_SESSION_NOTE; delete tableName=CLIENT_SESSION; delete tableName=USER_SESSION; createTable tableName=PROTOCOL_MAPPER; createTable tableName=PROTOCOL_MAPPER_CONFIG; createTable tableName=...		\N	4.33.0	\N	\N	7065933840
1.2.0.Beta1	psilva@redhat.com	META-INF/db2-jpa-changelog-1.2.0.Beta1.xml	2026-08-18 15:12:17.568653	6	MARK_RAN	9:543b5c9989f024fe35c6f6c5a97de88e	delete tableName=CLIENT_SESSION_ROLE; delete tableName=CLIENT_SESSION_NOTE; delete tableName=CLIENT_SESSION; delete tableName=USER_SESSION; createTable tableName=PROTOCOL_MAPPER; createTable tableName=PROTOCOL_MAPPER_CONFIG; createTable tableName=...		\N	4.33.0	\N	\N	7065933840
1.2.0.RC1	bburke@redhat.com	META-INF/jpa-changelog-1.2.0.CR1.xml	2026-08-18 15:12:17.645027	7	EXECUTED	9:765afebbe21cf5bbca048e632df38336	delete tableName=CLIENT_SESSION_ROLE; delete tableName=CLIENT_SESSION_NOTE; delete tableName=CLIENT_SESSION; delete tableName=USER_SESSION_NOTE; delete tableName=USER_SESSION; createTable tableName=MIGRATION_MODEL; createTable tableName=IDENTITY_P...		\N	4.33.0	\N	\N	7065933840
1.2.0.RC1	bburke@redhat.com	META-INF/db2-jpa-changelog-1.2.0.CR1.xml	2026-08-18 15:12:17.655293	8	MARK_RAN	9:db4a145ba11a6fdaefb397f6dbf829a1	delete tableName=CLIENT_SESSION_ROLE; delete tableName=CLIENT_SESSION_NOTE; delete tableName=CLIENT_SESSION; delete tableName=USER_SESSION_NOTE; delete tableName=USER_SESSION; createTable tableName=MIGRATION_MODEL; createTable tableName=IDENTITY_P...		\N	4.33.0	\N	\N	7065933840
1.2.0.Final	keycloak	META-INF/jpa-changelog-1.2.0.Final.xml	2026-08-18 15:12:17.662696	9	EXECUTED	9:9d05c7be10cdb873f8bcb41bc3a8ab23	update tableName=CLIENT; update tableName=CLIENT; update tableName=CLIENT		\N	4.33.0	\N	\N	7065933840
1.3.0	bburke@redhat.com	META-INF/jpa-changelog-1.3.0.xml	2026-08-18 15:12:17.726466	10	EXECUTED	9:18593702353128d53111f9b1ff0b82b8	delete tableName=CLIENT_SESSION_ROLE; delete tableName=CLIENT_SESSION_PROT_MAPPER; delete tableName=CLIENT_SESSION_NOTE; delete tableName=CLIENT_SESSION; delete tableName=USER_SESSION_NOTE; delete tableName=USER_SESSION; createTable tableName=ADMI...		\N	4.33.0	\N	\N	7065933840
1.4.0	bburke@redhat.com	META-INF/jpa-changelog-1.4.0.xml	2026-08-18 15:12:17.775456	11	EXECUTED	9:6122efe5f090e41a85c0f1c9e52cbb62	delete tableName=CLIENT_SESSION_AUTH_STATUS; delete tableName=CLIENT_SESSION_ROLE; delete tableName=CLIENT_SESSION_PROT_MAPPER; delete tableName=CLIENT_SESSION_NOTE; delete tableName=CLIENT_SESSION; delete tableName=USER_SESSION_NOTE; delete table...		\N	4.33.0	\N	\N	7065933840
1.4.0	bburke@redhat.com	META-INF/db2-jpa-changelog-1.4.0.xml	2026-08-18 15:12:17.783876	12	MARK_RAN	9:e1ff28bf7568451453f844c5d54bb0b5	delete tableName=CLIENT_SESSION_AUTH_STATUS; delete tableName=CLIENT_SESSION_ROLE; delete tableName=CLIENT_SESSION_PROT_MAPPER; delete tableName=CLIENT_SESSION_NOTE; delete tableName=CLIENT_SESSION; delete tableName=USER_SESSION_NOTE; delete table...		\N	4.33.0	\N	\N	7065933840
1.5.0	bburke@redhat.com	META-INF/jpa-changelog-1.5.0.xml	2026-08-18 15:12:17.801835	13	EXECUTED	9:7af32cd8957fbc069f796b61217483fd	delete tableName=CLIENT_SESSION_AUTH_STATUS; delete tableName=CLIENT_SESSION_ROLE; delete tableName=CLIENT_SESSION_PROT_MAPPER; delete tableName=CLIENT_SESSION_NOTE; delete tableName=CLIENT_SESSION; delete tableName=USER_SESSION_NOTE; delete table...		\N	4.33.0	\N	\N	7065933840
1.6.1_from15	mposolda@redhat.com	META-INF/jpa-changelog-1.6.1.xml	2026-08-18 15:12:17.816981	14	EXECUTED	9:6005e15e84714cd83226bf7879f54190	addColumn tableName=REALM; addColumn tableName=KEYCLOAK_ROLE; addColumn tableName=CLIENT; createTable tableName=OFFLINE_USER_SESSION; createTable tableName=OFFLINE_CLIENT_SESSION; addPrimaryKey constraintName=CONSTRAINT_OFFL_US_SES_PK2, tableName=...		\N	4.33.0	\N	\N	7065933840
1.6.1_from16-pre	mposolda@redhat.com	META-INF/jpa-changelog-1.6.1.xml	2026-08-18 15:12:17.820708	15	MARK_RAN	9:bf656f5a2b055d07f314431cae76f06c	delete tableName=OFFLINE_CLIENT_SESSION; delete tableName=OFFLINE_USER_SESSION		\N	4.33.0	\N	\N	7065933840
1.6.1_from16	mposolda@redhat.com	META-INF/jpa-changelog-1.6.1.xml	2026-08-18 15:12:17.824608	16	MARK_RAN	9:f8dadc9284440469dcf71e25ca6ab99b	dropPrimaryKey constraintName=CONSTRAINT_OFFLINE_US_SES_PK, tableName=OFFLINE_USER_SESSION; dropPrimaryKey constraintName=CONSTRAINT_OFFLINE_CL_SES_PK, tableName=OFFLINE_CLIENT_SESSION; addColumn tableName=OFFLINE_USER_SESSION; update tableName=OF...		\N	4.33.0	\N	\N	7065933840
1.6.1	mposolda@redhat.com	META-INF/jpa-changelog-1.6.1.xml	2026-08-18 15:12:17.828255	17	EXECUTED	9:d41d8cd98f00b204e9800998ecf8427e	empty		\N	4.33.0	\N	\N	7065933840
1.7.0	bburke@redhat.com	META-INF/jpa-changelog-1.7.0.xml	2026-08-18 15:12:17.865944	18	EXECUTED	9:3368ff0be4c2855ee2dd9ca813b38d8e	createTable tableName=KEYCLOAK_GROUP; createTable tableName=GROUP_ROLE_MAPPING; createTable tableName=GROUP_ATTRIBUTE; createTable tableName=USER_GROUP_MEMBERSHIP; createTable tableName=REALM_DEFAULT_GROUPS; addColumn tableName=IDENTITY_PROVIDER; ...		\N	4.33.0	\N	\N	7065933840
1.8.0	mposolda@redhat.com	META-INF/jpa-changelog-1.8.0.xml	2026-08-18 15:12:17.918316	19	EXECUTED	9:8ac2fb5dd030b24c0570a763ed75ed20	addColumn tableName=IDENTITY_PROVIDER; createTable tableName=CLIENT_TEMPLATE; createTable tableName=CLIENT_TEMPLATE_ATTRIBUTES; createTable tableName=TEMPLATE_SCOPE_MAPPING; dropNotNullConstraint columnName=CLIENT_ID, tableName=PROTOCOL_MAPPER; ad...		\N	4.33.0	\N	\N	7065933840
1.8.0-2	keycloak	META-INF/jpa-changelog-1.8.0.xml	2026-08-18 15:12:17.922988	20	EXECUTED	9:f91ddca9b19743db60e3057679810e6c	dropDefaultValue columnName=ALGORITHM, tableName=CREDENTIAL; update tableName=CREDENTIAL		\N	4.33.0	\N	\N	7065933840
22.0.5-24031	keycloak	META-INF/jpa-changelog-22.0.0.xml	2026-08-18 15:12:20.720969	119	MARK_RAN	9:a60d2d7b315ec2d3eba9e2f145f9df28	customChange		\N	4.33.0	\N	\N	7065933840
1.8.0	mposolda@redhat.com	META-INF/db2-jpa-changelog-1.8.0.xml	2026-08-18 15:12:17.925804	21	MARK_RAN	9:831e82914316dc8a57dc09d755f23c51	addColumn tableName=IDENTITY_PROVIDER; createTable tableName=CLIENT_TEMPLATE; createTable tableName=CLIENT_TEMPLATE_ATTRIBUTES; createTable tableName=TEMPLATE_SCOPE_MAPPING; dropNotNullConstraint columnName=CLIENT_ID, tableName=PROTOCOL_MAPPER; ad...		\N	4.33.0	\N	\N	7065933840
1.8.0-2	keycloak	META-INF/db2-jpa-changelog-1.8.0.xml	2026-08-18 15:12:17.928526	22	MARK_RAN	9:f91ddca9b19743db60e3057679810e6c	dropDefaultValue columnName=ALGORITHM, tableName=CREDENTIAL; update tableName=CREDENTIAL		\N	4.33.0	\N	\N	7065933840
1.9.0	mposolda@redhat.com	META-INF/jpa-changelog-1.9.0.xml	2026-08-18 15:12:17.986588	23	EXECUTED	9:bc3d0f9e823a69dc21e23e94c7a94bb1	update tableName=REALM; update tableName=REALM; update tableName=REALM; update tableName=REALM; update tableName=CREDENTIAL; update tableName=CREDENTIAL; update tableName=CREDENTIAL; update tableName=REALM; update tableName=REALM; customChange; dr...		\N	4.33.0	\N	\N	7065933840
1.9.1	keycloak	META-INF/jpa-changelog-1.9.1.xml	2026-08-18 15:12:17.993314	24	EXECUTED	9:c9999da42f543575ab790e76439a2679	modifyDataType columnName=PRIVATE_KEY, tableName=REALM; modifyDataType columnName=PUBLIC_KEY, tableName=REALM; modifyDataType columnName=CERTIFICATE, tableName=REALM		\N	4.33.0	\N	\N	7065933840
1.9.1	keycloak	META-INF/db2-jpa-changelog-1.9.1.xml	2026-08-18 15:12:17.995396	25	MARK_RAN	9:0d6c65c6f58732d81569e77b10ba301d	modifyDataType columnName=PRIVATE_KEY, tableName=REALM; modifyDataType columnName=CERTIFICATE, tableName=REALM		\N	4.33.0	\N	\N	7065933840
1.9.2	keycloak	META-INF/jpa-changelog-1.9.2.xml	2026-08-18 15:12:18.293005	26	EXECUTED	9:fc576660fc016ae53d2d4778d84d86d0	createIndex indexName=IDX_USER_EMAIL, tableName=USER_ENTITY; createIndex indexName=IDX_USER_ROLE_MAPPING, tableName=USER_ROLE_MAPPING; createIndex indexName=IDX_USER_GROUP_MAPPING, tableName=USER_GROUP_MEMBERSHIP; createIndex indexName=IDX_USER_CO...		\N	4.33.0	\N	\N	7065933840
authz-2.0.0	psilva@redhat.com	META-INF/jpa-changelog-authz-2.0.0.xml	2026-08-18 15:12:18.336201	27	EXECUTED	9:43ed6b0da89ff77206289e87eaa9c024	createTable tableName=RESOURCE_SERVER; addPrimaryKey constraintName=CONSTRAINT_FARS, tableName=RESOURCE_SERVER; addUniqueConstraint constraintName=UK_AU8TT6T700S9V50BU18WS5HA6, tableName=RESOURCE_SERVER; createTable tableName=RESOURCE_SERVER_RESOU...		\N	4.33.0	\N	\N	7065933840
authz-2.5.1	psilva@redhat.com	META-INF/jpa-changelog-authz-2.5.1.xml	2026-08-18 15:12:18.342929	28	EXECUTED	9:44bae577f551b3738740281eceb4ea70	update tableName=RESOURCE_SERVER_POLICY		\N	4.33.0	\N	\N	7065933840
2.1.0-KEYCLOAK-5461	bburke@redhat.com	META-INF/jpa-changelog-2.1.0.xml	2026-08-18 15:12:18.373384	29	EXECUTED	9:bd88e1f833df0420b01e114533aee5e8	createTable tableName=BROKER_LINK; createTable tableName=FED_USER_ATTRIBUTE; createTable tableName=FED_USER_CONSENT; createTable tableName=FED_USER_CONSENT_ROLE; createTable tableName=FED_USER_CONSENT_PROT_MAPPER; createTable tableName=FED_USER_CR...		\N	4.33.0	\N	\N	7065933840
2.2.0	bburke@redhat.com	META-INF/jpa-changelog-2.2.0.xml	2026-08-18 15:12:18.384557	30	EXECUTED	9:a7022af5267f019d020edfe316ef4371	addColumn tableName=ADMIN_EVENT_ENTITY; createTable tableName=CREDENTIAL_ATTRIBUTE; createTable tableName=FED_CREDENTIAL_ATTRIBUTE; modifyDataType columnName=VALUE, tableName=CREDENTIAL; addForeignKeyConstraint baseTableName=FED_CREDENTIAL_ATTRIBU...		\N	4.33.0	\N	\N	7065933840
2.3.0	bburke@redhat.com	META-INF/jpa-changelog-2.3.0.xml	2026-08-18 15:12:18.397127	31	EXECUTED	9:fc155c394040654d6a79227e56f5e25a	createTable tableName=FEDERATED_USER; addPrimaryKey constraintName=CONSTR_FEDERATED_USER, tableName=FEDERATED_USER; dropDefaultValue columnName=TOTP, tableName=USER_ENTITY; dropColumn columnName=TOTP, tableName=USER_ENTITY; addColumn tableName=IDE...		\N	4.33.0	\N	\N	7065933840
2.4.0	bburke@redhat.com	META-INF/jpa-changelog-2.4.0.xml	2026-08-18 15:12:18.401981	32	EXECUTED	9:eac4ffb2a14795e5dc7b426063e54d88	customChange		\N	4.33.0	\N	\N	7065933840
2.5.0	bburke@redhat.com	META-INF/jpa-changelog-2.5.0.xml	2026-08-18 15:12:18.406458	33	EXECUTED	9:54937c05672568c4c64fc9524c1e9462	customChange; modifyDataType columnName=USER_ID, tableName=OFFLINE_USER_SESSION		\N	4.33.0	\N	\N	7065933840
2.5.0-unicode-oracle	hmlnarik@redhat.com	META-INF/jpa-changelog-2.5.0.xml	2026-08-18 15:12:18.408669	34	MARK_RAN	9:f9753208029f582525ed12011a19d054	modifyDataType columnName=DESCRIPTION, tableName=AUTHENTICATION_FLOW; modifyDataType columnName=DESCRIPTION, tableName=CLIENT_TEMPLATE; modifyDataType columnName=DESCRIPTION, tableName=RESOURCE_SERVER_POLICY; modifyDataType columnName=DESCRIPTION,...		\N	4.33.0	\N	\N	7065933840
2.5.0-unicode-other-dbs	hmlnarik@redhat.com	META-INF/jpa-changelog-2.5.0.xml	2026-08-18 15:12:18.419558	35	EXECUTED	9:33d72168746f81f98ae3a1e8e0ca3554	modifyDataType columnName=DESCRIPTION, tableName=AUTHENTICATION_FLOW; modifyDataType columnName=DESCRIPTION, tableName=CLIENT_TEMPLATE; modifyDataType columnName=DESCRIPTION, tableName=RESOURCE_SERVER_POLICY; modifyDataType columnName=DESCRIPTION,...		\N	4.33.0	\N	\N	7065933840
2.5.0-duplicate-email-support	slawomir@dabek.name	META-INF/jpa-changelog-2.5.0.xml	2026-08-18 15:12:18.425396	36	EXECUTED	9:61b6d3d7a4c0e0024b0c839da283da0c	addColumn tableName=REALM		\N	4.33.0	\N	\N	7065933840
2.5.0-unique-group-names	hmlnarik@redhat.com	META-INF/jpa-changelog-2.5.0.xml	2026-08-18 15:12:18.429817	37	EXECUTED	9:8dcac7bdf7378e7d823cdfddebf72fda	addUniqueConstraint constraintName=SIBLING_NAMES, tableName=KEYCLOAK_GROUP		\N	4.33.0	\N	\N	7065933840
2.5.1	bburke@redhat.com	META-INF/jpa-changelog-2.5.1.xml	2026-08-18 15:12:18.43398	38	EXECUTED	9:a2b870802540cb3faa72098db5388af3	addColumn tableName=FED_USER_CONSENT		\N	4.33.0	\N	\N	7065933840
3.0.0	bburke@redhat.com	META-INF/jpa-changelog-3.0.0.xml	2026-08-18 15:12:18.438697	39	EXECUTED	9:132a67499ba24bcc54fb5cbdcfe7e4c0	addColumn tableName=IDENTITY_PROVIDER		\N	4.33.0	\N	\N	7065933840
3.2.0-fix	keycloak	META-INF/jpa-changelog-3.2.0.xml	2026-08-18 15:12:18.44041	40	MARK_RAN	9:938f894c032f5430f2b0fafb1a243462	addNotNullConstraint columnName=REALM_ID, tableName=CLIENT_INITIAL_ACCESS		\N	4.33.0	\N	\N	7065933840
3.2.0-fix-with-keycloak-5416	keycloak	META-INF/jpa-changelog-3.2.0.xml	2026-08-18 15:12:18.442309	41	MARK_RAN	9:845c332ff1874dc5d35974b0babf3006	dropIndex indexName=IDX_CLIENT_INIT_ACC_REALM, tableName=CLIENT_INITIAL_ACCESS; addNotNullConstraint columnName=REALM_ID, tableName=CLIENT_INITIAL_ACCESS; createIndex indexName=IDX_CLIENT_INIT_ACC_REALM, tableName=CLIENT_INITIAL_ACCESS		\N	4.33.0	\N	\N	7065933840
3.2.0-fix-offline-sessions	hmlnarik	META-INF/jpa-changelog-3.2.0.xml	2026-08-18 15:12:18.447538	42	EXECUTED	9:fc86359c079781adc577c5a217e4d04c	customChange		\N	4.33.0	\N	\N	7065933840
3.2.0-fixed	keycloak	META-INF/jpa-changelog-3.2.0.xml	2026-08-18 15:12:19.52212	43	EXECUTED	9:59a64800e3c0d09b825f8a3b444fa8f4	addColumn tableName=REALM; dropPrimaryKey constraintName=CONSTRAINT_OFFL_CL_SES_PK2, tableName=OFFLINE_CLIENT_SESSION; dropColumn columnName=CLIENT_SESSION_ID, tableName=OFFLINE_CLIENT_SESSION; addPrimaryKey constraintName=CONSTRAINT_OFFL_CL_SES_P...		\N	4.33.0	\N	\N	7065933840
3.3.0	keycloak	META-INF/jpa-changelog-3.3.0.xml	2026-08-18 15:12:19.530095	44	EXECUTED	9:d48d6da5c6ccf667807f633fe489ce88	addColumn tableName=USER_ENTITY		\N	4.33.0	\N	\N	7065933840
authz-3.4.0.CR1-resource-server-pk-change-part1	glavoie@gmail.com	META-INF/jpa-changelog-authz-3.4.0.CR1.xml	2026-08-18 15:12:19.535722	45	EXECUTED	9:dde36f7973e80d71fceee683bc5d2951	addColumn tableName=RESOURCE_SERVER_POLICY; addColumn tableName=RESOURCE_SERVER_RESOURCE; addColumn tableName=RESOURCE_SERVER_SCOPE		\N	4.33.0	\N	\N	7065933840
authz-3.4.0.CR1-resource-server-pk-change-part2-KEYCLOAK-6095	hmlnarik@redhat.com	META-INF/jpa-changelog-authz-3.4.0.CR1.xml	2026-08-18 15:12:19.540789	46	EXECUTED	9:b855e9b0a406b34fa323235a0cf4f640	customChange		\N	4.33.0	\N	\N	7065933840
authz-3.4.0.CR1-resource-server-pk-change-part3-fixed	glavoie@gmail.com	META-INF/jpa-changelog-authz-3.4.0.CR1.xml	2026-08-18 15:12:19.54274	47	MARK_RAN	9:51abbacd7b416c50c4421a8cabf7927e	dropIndex indexName=IDX_RES_SERV_POL_RES_SERV, tableName=RESOURCE_SERVER_POLICY; dropIndex indexName=IDX_RES_SRV_RES_RES_SRV, tableName=RESOURCE_SERVER_RESOURCE; dropIndex indexName=IDX_RES_SRV_SCOPE_RES_SRV, tableName=RESOURCE_SERVER_SCOPE		\N	4.33.0	\N	\N	7065933840
authz-3.4.0.CR1-resource-server-pk-change-part3-fixed-nodropindex	glavoie@gmail.com	META-INF/jpa-changelog-authz-3.4.0.CR1.xml	2026-08-18 15:12:19.621429	48	EXECUTED	9:bdc99e567b3398bac83263d375aad143	addNotNullConstraint columnName=RESOURCE_SERVER_CLIENT_ID, tableName=RESOURCE_SERVER_POLICY; addNotNullConstraint columnName=RESOURCE_SERVER_CLIENT_ID, tableName=RESOURCE_SERVER_RESOURCE; addNotNullConstraint columnName=RESOURCE_SERVER_CLIENT_ID, ...		\N	4.33.0	\N	\N	7065933840
authn-3.4.0.CR1-refresh-token-max-reuse	glavoie@gmail.com	META-INF/jpa-changelog-authz-3.4.0.CR1.xml	2026-08-18 15:12:19.628182	49	EXECUTED	9:d198654156881c46bfba39abd7769e69	addColumn tableName=REALM		\N	4.33.0	\N	\N	7065933840
3.4.0	keycloak	META-INF/jpa-changelog-3.4.0.xml	2026-08-18 15:12:19.642962	50	EXECUTED	9:cfdd8736332ccdd72c5256ccb42335db	addPrimaryKey constraintName=CONSTRAINT_REALM_DEFAULT_ROLES, tableName=REALM_DEFAULT_ROLES; addPrimaryKey constraintName=CONSTRAINT_COMPOSITE_ROLE, tableName=COMPOSITE_ROLE; addPrimaryKey constraintName=CONSTR_REALM_DEFAULT_GROUPS, tableName=REALM...		\N	4.33.0	\N	\N	7065933840
3.4.0-KEYCLOAK-5230	hmlnarik@redhat.com	META-INF/jpa-changelog-3.4.0.xml	2026-08-18 15:12:19.840261	51	EXECUTED	9:7c84de3d9bd84d7f077607c1a4dcb714	createIndex indexName=IDX_FU_ATTRIBUTE, tableName=FED_USER_ATTRIBUTE; createIndex indexName=IDX_FU_CONSENT, tableName=FED_USER_CONSENT; createIndex indexName=IDX_FU_CONSENT_RU, tableName=FED_USER_CONSENT; createIndex indexName=IDX_FU_CREDENTIAL, t...		\N	4.33.0	\N	\N	7065933840
3.4.1	psilva@redhat.com	META-INF/jpa-changelog-3.4.1.xml	2026-08-18 15:12:19.847696	52	EXECUTED	9:5a6bb36cbefb6a9d6928452c0852af2d	modifyDataType columnName=VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
3.4.2	keycloak	META-INF/jpa-changelog-3.4.2.xml	2026-08-18 15:12:19.851146	53	EXECUTED	9:8f23e334dbc59f82e0a328373ca6ced0	update tableName=REALM		\N	4.33.0	\N	\N	7065933840
3.4.2-KEYCLOAK-5172	mkanis@redhat.com	META-INF/jpa-changelog-3.4.2.xml	2026-08-18 15:12:19.854276	54	EXECUTED	9:9156214268f09d970cdf0e1564d866af	update tableName=CLIENT		\N	4.33.0	\N	\N	7065933840
4.0.0-KEYCLOAK-6335	bburke@redhat.com	META-INF/jpa-changelog-4.0.0.xml	2026-08-18 15:12:19.859148	55	EXECUTED	9:db806613b1ed154826c02610b7dbdf74	createTable tableName=CLIENT_AUTH_FLOW_BINDINGS; addPrimaryKey constraintName=C_CLI_FLOW_BIND, tableName=CLIENT_AUTH_FLOW_BINDINGS		\N	4.33.0	\N	\N	7065933840
4.0.0-CLEANUP-UNUSED-TABLE	bburke@redhat.com	META-INF/jpa-changelog-4.0.0.xml	2026-08-18 15:12:19.862742	56	EXECUTED	9:229a041fb72d5beac76bb94a5fa709de	dropTable tableName=CLIENT_IDENTITY_PROV_MAPPING		\N	4.33.0	\N	\N	7065933840
4.0.0-KEYCLOAK-6228	bburke@redhat.com	META-INF/jpa-changelog-4.0.0.xml	2026-08-18 15:12:19.886296	57	EXECUTED	9:079899dade9c1e683f26b2aa9ca6ff04	dropUniqueConstraint constraintName=UK_JKUWUVD56ONTGSUHOGM8UEWRT, tableName=USER_CONSENT; dropNotNullConstraint columnName=CLIENT_ID, tableName=USER_CONSENT; addColumn tableName=USER_CONSENT; addUniqueConstraint constraintName=UK_JKUWUVD56ONTGSUHO...		\N	4.33.0	\N	\N	7065933840
4.0.0-KEYCLOAK-5579-fixed	mposolda@redhat.com	META-INF/jpa-changelog-4.0.0.xml	2026-08-18 15:12:20.084973	58	EXECUTED	9:139b79bcbbfe903bb1c2d2a4dbf001d9	dropForeignKeyConstraint baseTableName=CLIENT_TEMPLATE_ATTRIBUTES, constraintName=FK_CL_TEMPL_ATTR_TEMPL; renameTable newTableName=CLIENT_SCOPE_ATTRIBUTES, oldTableName=CLIENT_TEMPLATE_ATTRIBUTES; renameColumn newColumnName=SCOPE_ID, oldColumnName...		\N	4.33.0	\N	\N	7065933840
authz-4.0.0.CR1	psilva@redhat.com	META-INF/jpa-changelog-authz-4.0.0.CR1.xml	2026-08-18 15:12:20.114197	59	EXECUTED	9:b55738ad889860c625ba2bf483495a04	createTable tableName=RESOURCE_SERVER_PERM_TICKET; addPrimaryKey constraintName=CONSTRAINT_FAPMT, tableName=RESOURCE_SERVER_PERM_TICKET; addForeignKeyConstraint baseTableName=RESOURCE_SERVER_PERM_TICKET, constraintName=FK_FRSRHO213XCX4WNKOG82SSPMT...		\N	4.33.0	\N	\N	7065933840
authz-4.0.0.Beta3	psilva@redhat.com	META-INF/jpa-changelog-authz-4.0.0.Beta3.xml	2026-08-18 15:12:20.128783	60	EXECUTED	9:e0057eac39aa8fc8e09ac6cfa4ae15fe	addColumn tableName=RESOURCE_SERVER_POLICY; addColumn tableName=RESOURCE_SERVER_PERM_TICKET; addForeignKeyConstraint baseTableName=RESOURCE_SERVER_PERM_TICKET, constraintName=FK_FRSRPO2128CX4WNKOG82SSRFY, referencedTableName=RESOURCE_SERVER_POLICY		\N	4.33.0	\N	\N	7065933840
authz-4.2.0.Final	mhajas@redhat.com	META-INF/jpa-changelog-authz-4.2.0.Final.xml	2026-08-18 15:12:20.142976	61	EXECUTED	9:42a33806f3a0443fe0e7feeec821326c	createTable tableName=RESOURCE_URIS; addForeignKeyConstraint baseTableName=RESOURCE_URIS, constraintName=FK_RESOURCE_SERVER_URIS, referencedTableName=RESOURCE_SERVER_RESOURCE; customChange; dropColumn columnName=URI, tableName=RESOURCE_SERVER_RESO...		\N	4.33.0	\N	\N	7065933840
authz-4.2.0.Final-KEYCLOAK-9944	hmlnarik@redhat.com	META-INF/jpa-changelog-authz-4.2.0.Final.xml	2026-08-18 15:12:20.149957	62	EXECUTED	9:9968206fca46eecc1f51db9c024bfe56	addPrimaryKey constraintName=CONSTRAINT_RESOUR_URIS_PK, tableName=RESOURCE_URIS		\N	4.33.0	\N	\N	7065933840
4.2.0-KEYCLOAK-6313	wadahiro@gmail.com	META-INF/jpa-changelog-4.2.0.xml	2026-08-18 15:12:20.155691	63	EXECUTED	9:92143a6daea0a3f3b8f598c97ce55c3d	addColumn tableName=REQUIRED_ACTION_PROVIDER		\N	4.33.0	\N	\N	7065933840
4.3.0-KEYCLOAK-7984	wadahiro@gmail.com	META-INF/jpa-changelog-4.3.0.xml	2026-08-18 15:12:20.159175	64	EXECUTED	9:82bab26a27195d889fb0429003b18f40	update tableName=REQUIRED_ACTION_PROVIDER		\N	4.33.0	\N	\N	7065933840
4.6.0-KEYCLOAK-7950	psilva@redhat.com	META-INF/jpa-changelog-4.6.0.xml	2026-08-18 15:12:20.163749	65	EXECUTED	9:e590c88ddc0b38b0ae4249bbfcb5abc3	update tableName=RESOURCE_SERVER_RESOURCE		\N	4.33.0	\N	\N	7065933840
4.6.0-KEYCLOAK-8377	keycloak	META-INF/jpa-changelog-4.6.0.xml	2026-08-18 15:12:20.198389	66	EXECUTED	9:5c1f475536118dbdc38d5d7977950cc0	createTable tableName=ROLE_ATTRIBUTE; addPrimaryKey constraintName=CONSTRAINT_ROLE_ATTRIBUTE_PK, tableName=ROLE_ATTRIBUTE; addForeignKeyConstraint baseTableName=ROLE_ATTRIBUTE, constraintName=FK_ROLE_ATTRIBUTE_ID, referencedTableName=KEYCLOAK_ROLE...		\N	4.33.0	\N	\N	7065933840
4.6.0-KEYCLOAK-8555	gideonray@gmail.com	META-INF/jpa-changelog-4.6.0.xml	2026-08-18 15:12:20.233068	67	EXECUTED	9:e7c9f5f9c4d67ccbbcc215440c718a17	createIndex indexName=IDX_COMPONENT_PROVIDER_TYPE, tableName=COMPONENT		\N	4.33.0	\N	\N	7065933840
4.7.0-KEYCLOAK-1267	sguilhen@redhat.com	META-INF/jpa-changelog-4.7.0.xml	2026-08-18 15:12:20.237784	68	EXECUTED	9:88e0bfdda924690d6f4e430c53447dd5	addColumn tableName=REALM		\N	4.33.0	\N	\N	7065933840
4.7.0-KEYCLOAK-7275	keycloak	META-INF/jpa-changelog-4.7.0.xml	2026-08-18 15:12:20.267508	69	EXECUTED	9:f53177f137e1c46b6a88c59ec1cb5218	renameColumn newColumnName=CREATED_ON, oldColumnName=LAST_SESSION_REFRESH, tableName=OFFLINE_USER_SESSION; addNotNullConstraint columnName=CREATED_ON, tableName=OFFLINE_USER_SESSION; addColumn tableName=OFFLINE_USER_SESSION; customChange; createIn...		\N	4.33.0	\N	\N	7065933840
4.8.0-KEYCLOAK-8835	sguilhen@redhat.com	META-INF/jpa-changelog-4.8.0.xml	2026-08-18 15:12:20.275125	70	EXECUTED	9:a74d33da4dc42a37ec27121580d1459f	addNotNullConstraint columnName=SSO_MAX_LIFESPAN_REMEMBER_ME, tableName=REALM; addNotNullConstraint columnName=SSO_IDLE_TIMEOUT_REMEMBER_ME, tableName=REALM		\N	4.33.0	\N	\N	7065933840
authz-7.0.0-KEYCLOAK-10443	psilva@redhat.com	META-INF/jpa-changelog-authz-7.0.0.xml	2026-08-18 15:12:20.279799	71	EXECUTED	9:fd4ade7b90c3b67fae0bfcfcb42dfb5f	addColumn tableName=RESOURCE_SERVER		\N	4.33.0	\N	\N	7065933840
8.0.0-adding-credential-columns	keycloak	META-INF/jpa-changelog-8.0.0.xml	2026-08-18 15:12:20.28586	72	EXECUTED	9:aa072ad090bbba210d8f18781b8cebf4	addColumn tableName=CREDENTIAL; addColumn tableName=FED_USER_CREDENTIAL		\N	4.33.0	\N	\N	7065933840
8.0.0-updating-credential-data-not-oracle-fixed	keycloak	META-INF/jpa-changelog-8.0.0.xml	2026-08-18 15:12:20.293731	73	EXECUTED	9:1ae6be29bab7c2aa376f6983b932be37	update tableName=CREDENTIAL; update tableName=CREDENTIAL; update tableName=CREDENTIAL; update tableName=FED_USER_CREDENTIAL; update tableName=FED_USER_CREDENTIAL; update tableName=FED_USER_CREDENTIAL		\N	4.33.0	\N	\N	7065933840
8.0.0-updating-credential-data-oracle-fixed	keycloak	META-INF/jpa-changelog-8.0.0.xml	2026-08-18 15:12:20.296081	74	MARK_RAN	9:14706f286953fc9a25286dbd8fb30d97	update tableName=CREDENTIAL; update tableName=CREDENTIAL; update tableName=CREDENTIAL; update tableName=FED_USER_CREDENTIAL; update tableName=FED_USER_CREDENTIAL; update tableName=FED_USER_CREDENTIAL		\N	4.33.0	\N	\N	7065933840
8.0.0-credential-cleanup-fixed	keycloak	META-INF/jpa-changelog-8.0.0.xml	2026-08-18 15:12:20.308376	75	EXECUTED	9:2b9cc12779be32c5b40e2e67711a218b	dropDefaultValue columnName=COUNTER, tableName=CREDENTIAL; dropDefaultValue columnName=DIGITS, tableName=CREDENTIAL; dropDefaultValue columnName=PERIOD, tableName=CREDENTIAL; dropDefaultValue columnName=ALGORITHM, tableName=CREDENTIAL; dropColumn ...		\N	4.33.0	\N	\N	7065933840
8.0.0-resource-tag-support	keycloak	META-INF/jpa-changelog-8.0.0.xml	2026-08-18 15:12:20.328602	76	EXECUTED	9:91fa186ce7a5af127a2d7a91ee083cc5	addColumn tableName=MIGRATION_MODEL; createIndex indexName=IDX_UPDATE_TIME, tableName=MIGRATION_MODEL		\N	4.33.0	\N	\N	7065933840
9.0.0-always-display-client	keycloak	META-INF/jpa-changelog-9.0.0.xml	2026-08-18 15:12:20.331614	77	EXECUTED	9:6335e5c94e83a2639ccd68dd24e2e5ad	addColumn tableName=CLIENT		\N	4.33.0	\N	\N	7065933840
9.0.0-drop-constraints-for-column-increase	keycloak	META-INF/jpa-changelog-9.0.0.xml	2026-08-18 15:12:20.332845	78	MARK_RAN	9:6bdb5658951e028bfe16fa0a8228b530	dropUniqueConstraint constraintName=UK_FRSR6T700S9V50BU18WS5PMT, tableName=RESOURCE_SERVER_PERM_TICKET; dropUniqueConstraint constraintName=UK_FRSR6T700S9V50BU18WS5HA6, tableName=RESOURCE_SERVER_RESOURCE; dropPrimaryKey constraintName=CONSTRAINT_O...		\N	4.33.0	\N	\N	7065933840
9.0.0-increase-column-size-federated-fk	keycloak	META-INF/jpa-changelog-9.0.0.xml	2026-08-18 15:12:20.33954	79	EXECUTED	9:d5bc15a64117ccad481ce8792d4c608f	modifyDataType columnName=CLIENT_ID, tableName=FED_USER_CONSENT; modifyDataType columnName=CLIENT_REALM_CONSTRAINT, tableName=KEYCLOAK_ROLE; modifyDataType columnName=OWNER, tableName=RESOURCE_SERVER_POLICY; modifyDataType columnName=CLIENT_ID, ta...		\N	4.33.0	\N	\N	7065933840
9.0.0-recreate-constraints-after-column-increase	keycloak	META-INF/jpa-changelog-9.0.0.xml	2026-08-18 15:12:20.34105	80	MARK_RAN	9:077cba51999515f4d3e7ad5619ab592c	addNotNullConstraint columnName=CLIENT_ID, tableName=OFFLINE_CLIENT_SESSION; addNotNullConstraint columnName=OWNER, tableName=RESOURCE_SERVER_PERM_TICKET; addNotNullConstraint columnName=REQUESTER, tableName=RESOURCE_SERVER_PERM_TICKET; addNotNull...		\N	4.33.0	\N	\N	7065933840
9.0.1-add-index-to-client.client_id	keycloak	META-INF/jpa-changelog-9.0.1.xml	2026-08-18 15:12:20.357454	81	EXECUTED	9:be969f08a163bf47c6b9e9ead8ac2afb	createIndex indexName=IDX_CLIENT_ID, tableName=CLIENT		\N	4.33.0	\N	\N	7065933840
9.0.1-KEYCLOAK-12579-drop-constraints	keycloak	META-INF/jpa-changelog-9.0.1.xml	2026-08-18 15:12:20.358878	82	MARK_RAN	9:6d3bb4408ba5a72f39bd8a0b301ec6e3	dropUniqueConstraint constraintName=SIBLING_NAMES, tableName=KEYCLOAK_GROUP		\N	4.33.0	\N	\N	7065933840
9.0.1-KEYCLOAK-12579-add-not-null-constraint	keycloak	META-INF/jpa-changelog-9.0.1.xml	2026-08-18 15:12:20.362122	83	EXECUTED	9:966bda61e46bebf3cc39518fbed52fa7	addNotNullConstraint columnName=PARENT_GROUP, tableName=KEYCLOAK_GROUP		\N	4.33.0	\N	\N	7065933840
9.0.1-KEYCLOAK-12579-recreate-constraints	keycloak	META-INF/jpa-changelog-9.0.1.xml	2026-08-18 15:12:20.363526	84	MARK_RAN	9:8dcac7bdf7378e7d823cdfddebf72fda	addUniqueConstraint constraintName=SIBLING_NAMES, tableName=KEYCLOAK_GROUP		\N	4.33.0	\N	\N	7065933840
9.0.1-add-index-to-events	keycloak	META-INF/jpa-changelog-9.0.1.xml	2026-08-18 15:12:20.38094	85	EXECUTED	9:7d93d602352a30c0c317e6a609b56599	createIndex indexName=IDX_EVENT_TIME, tableName=EVENT_ENTITY		\N	4.33.0	\N	\N	7065933840
map-remove-ri	keycloak	META-INF/jpa-changelog-11.0.0.xml	2026-08-18 15:12:20.384358	86	EXECUTED	9:71c5969e6cdd8d7b6f47cebc86d37627	dropForeignKeyConstraint baseTableName=REALM, constraintName=FK_TRAF444KK6QRKMS7N56AIWQ5Y; dropForeignKeyConstraint baseTableName=KEYCLOAK_ROLE, constraintName=FK_KJHO5LE2C0RAL09FL8CM9WFW9		\N	4.33.0	\N	\N	7065933840
map-remove-ri	keycloak	META-INF/jpa-changelog-12.0.0.xml	2026-08-18 15:12:20.38797	87	EXECUTED	9:a9ba7d47f065f041b7da856a81762021	dropForeignKeyConstraint baseTableName=REALM_DEFAULT_GROUPS, constraintName=FK_DEF_GROUPS_GROUP; dropForeignKeyConstraint baseTableName=REALM_DEFAULT_ROLES, constraintName=FK_H4WPD7W4HSOOLNI3H0SW7BTJE; dropForeignKeyConstraint baseTableName=CLIENT...		\N	4.33.0	\N	\N	7065933840
12.1.0-add-realm-localization-table	keycloak	META-INF/jpa-changelog-12.0.0.xml	2026-08-18 15:12:20.392159	88	EXECUTED	9:fffabce2bc01e1a8f5110d5278500065	createTable tableName=REALM_LOCALIZATIONS; addPrimaryKey tableName=REALM_LOCALIZATIONS		\N	4.33.0	\N	\N	7065933840
default-roles	keycloak	META-INF/jpa-changelog-13.0.0.xml	2026-08-18 15:12:20.39573	89	EXECUTED	9:fa8a5b5445e3857f4b010bafb5009957	addColumn tableName=REALM; customChange		\N	4.33.0	\N	\N	7065933840
default-roles-cleanup	keycloak	META-INF/jpa-changelog-13.0.0.xml	2026-08-18 15:12:20.398977	90	EXECUTED	9:67ac3241df9a8582d591c5ed87125f39	dropTable tableName=REALM_DEFAULT_ROLES; dropTable tableName=CLIENT_DEFAULT_ROLES		\N	4.33.0	\N	\N	7065933840
13.0.0-KEYCLOAK-16844	keycloak	META-INF/jpa-changelog-13.0.0.xml	2026-08-18 15:12:20.416166	91	EXECUTED	9:ad1194d66c937e3ffc82386c050ba089	createIndex indexName=IDX_OFFLINE_USS_PRELOAD, tableName=OFFLINE_USER_SESSION		\N	4.33.0	\N	\N	7065933840
map-remove-ri-13.0.0	keycloak	META-INF/jpa-changelog-13.0.0.xml	2026-08-18 15:12:20.420015	92	EXECUTED	9:d9be619d94af5a2f5d07b9f003543b91	dropForeignKeyConstraint baseTableName=DEFAULT_CLIENT_SCOPE, constraintName=FK_R_DEF_CLI_SCOPE_SCOPE; dropForeignKeyConstraint baseTableName=CLIENT_SCOPE_CLIENT, constraintName=FK_C_CLI_SCOPE_SCOPE; dropForeignKeyConstraint baseTableName=CLIENT_SC...		\N	4.33.0	\N	\N	7065933840
13.0.0-KEYCLOAK-17992-drop-constraints	keycloak	META-INF/jpa-changelog-13.0.0.xml	2026-08-18 15:12:20.421075	93	MARK_RAN	9:544d201116a0fcc5a5da0925fbbc3bde	dropPrimaryKey constraintName=C_CLI_SCOPE_BIND, tableName=CLIENT_SCOPE_CLIENT; dropIndex indexName=IDX_CLSCOPE_CL, tableName=CLIENT_SCOPE_CLIENT; dropIndex indexName=IDX_CL_CLSCOPE, tableName=CLIENT_SCOPE_CLIENT		\N	4.33.0	\N	\N	7065933840
13.0.0-increase-column-size-federated	keycloak	META-INF/jpa-changelog-13.0.0.xml	2026-08-18 15:12:20.424873	94	EXECUTED	9:43c0c1055b6761b4b3e89de76d612ccf	modifyDataType columnName=CLIENT_ID, tableName=CLIENT_SCOPE_CLIENT; modifyDataType columnName=SCOPE_ID, tableName=CLIENT_SCOPE_CLIENT		\N	4.33.0	\N	\N	7065933840
13.0.0-KEYCLOAK-17992-recreate-constraints	keycloak	META-INF/jpa-changelog-13.0.0.xml	2026-08-18 15:12:20.42661	95	MARK_RAN	9:8bd711fd0330f4fe980494ca43ab1139	addNotNullConstraint columnName=CLIENT_ID, tableName=CLIENT_SCOPE_CLIENT; addNotNullConstraint columnName=SCOPE_ID, tableName=CLIENT_SCOPE_CLIENT; addPrimaryKey constraintName=C_CLI_SCOPE_BIND, tableName=CLIENT_SCOPE_CLIENT; createIndex indexName=...		\N	4.33.0	\N	\N	7065933840
json-string-accomodation-fixed	keycloak	META-INF/jpa-changelog-13.0.0.xml	2026-08-18 15:12:20.430525	96	EXECUTED	9:e07d2bc0970c348bb06fb63b1f82ddbf	addColumn tableName=REALM_ATTRIBUTE; update tableName=REALM_ATTRIBUTE; dropColumn columnName=VALUE, tableName=REALM_ATTRIBUTE; renameColumn newColumnName=VALUE, oldColumnName=VALUE_NEW, tableName=REALM_ATTRIBUTE		\N	4.33.0	\N	\N	7065933840
14.0.0-KEYCLOAK-11019	keycloak	META-INF/jpa-changelog-14.0.0.xml	2026-08-18 15:12:20.479147	97	EXECUTED	9:24fb8611e97f29989bea412aa38d12b7	createIndex indexName=IDX_OFFLINE_CSS_PRELOAD, tableName=OFFLINE_CLIENT_SESSION; createIndex indexName=IDX_OFFLINE_USS_BY_USER, tableName=OFFLINE_USER_SESSION; createIndex indexName=IDX_OFFLINE_USS_BY_USERSESS, tableName=OFFLINE_USER_SESSION		\N	4.33.0	\N	\N	7065933840
14.0.0-KEYCLOAK-18286	keycloak	META-INF/jpa-changelog-14.0.0.xml	2026-08-18 15:12:20.481938	98	MARK_RAN	9:259f89014ce2506ee84740cbf7163aa7	createIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
14.0.0-KEYCLOAK-18286-revert	keycloak	META-INF/jpa-changelog-14.0.0.xml	2026-08-18 15:12:20.489395	99	MARK_RAN	9:04baaf56c116ed19951cbc2cca584022	dropIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
14.0.0-KEYCLOAK-18286-supported-dbs	keycloak	META-INF/jpa-changelog-14.0.0.xml	2026-08-18 15:12:20.507189	100	EXECUTED	9:60ca84a0f8c94ec8c3504a5a3bc88ee8	createIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
14.0.0-KEYCLOAK-18286-unsupported-dbs	keycloak	META-INF/jpa-changelog-14.0.0.xml	2026-08-18 15:12:20.508844	101	MARK_RAN	9:d3d977031d431db16e2c181ce49d73e9	createIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
KEYCLOAK-17267-add-index-to-user-attributes	keycloak	META-INF/jpa-changelog-14.0.0.xml	2026-08-18 15:12:20.527339	102	EXECUTED	9:0b305d8d1277f3a89a0a53a659ad274c	createIndex indexName=IDX_USER_ATTRIBUTE_NAME, tableName=USER_ATTRIBUTE		\N	4.33.0	\N	\N	7065933840
KEYCLOAK-18146-add-saml-art-binding-identifier	keycloak	META-INF/jpa-changelog-14.0.0.xml	2026-08-18 15:12:20.529721	103	EXECUTED	9:2c374ad2cdfe20e2905a84c8fac48460	customChange		\N	4.33.0	\N	\N	7065933840
15.0.0-KEYCLOAK-18467	keycloak	META-INF/jpa-changelog-15.0.0.xml	2026-08-18 15:12:20.53328	104	EXECUTED	9:47a760639ac597360a8219f5b768b4de	addColumn tableName=REALM_LOCALIZATIONS; update tableName=REALM_LOCALIZATIONS; dropColumn columnName=TEXTS, tableName=REALM_LOCALIZATIONS; renameColumn newColumnName=TEXTS, oldColumnName=TEXTS_NEW, tableName=REALM_LOCALIZATIONS; addNotNullConstrai...		\N	4.33.0	\N	\N	7065933840
17.0.0-9562	keycloak	META-INF/jpa-changelog-17.0.0.xml	2026-08-18 15:12:20.558385	105	EXECUTED	9:a6272f0576727dd8cad2522335f5d99e	createIndex indexName=IDX_USER_SERVICE_ACCOUNT, tableName=USER_ENTITY		\N	4.33.0	\N	\N	7065933840
18.0.0-10625-IDX_ADMIN_EVENT_TIME	keycloak	META-INF/jpa-changelog-18.0.0.xml	2026-08-18 15:12:20.58967	106	EXECUTED	9:015479dbd691d9cc8669282f4828c41d	createIndex indexName=IDX_ADMIN_EVENT_TIME, tableName=ADMIN_EVENT_ENTITY		\N	4.33.0	\N	\N	7065933840
18.0.15-30992-index-consent	keycloak	META-INF/jpa-changelog-18.0.15.xml	2026-08-18 15:12:20.618307	107	EXECUTED	9:80071ede7a05604b1f4906f3bf3b00f0	createIndex indexName=IDX_USCONSENT_SCOPE_ID, tableName=USER_CONSENT_CLIENT_SCOPE		\N	4.33.0	\N	\N	7065933840
19.0.0-10135	keycloak	META-INF/jpa-changelog-19.0.0.xml	2026-08-18 15:12:20.623063	108	EXECUTED	9:9518e495fdd22f78ad6425cc30630221	customChange		\N	4.33.0	\N	\N	7065933840
20.0.0-12964-supported-dbs	keycloak	META-INF/jpa-changelog-20.0.0.xml	2026-08-18 15:12:20.651066	109	EXECUTED	9:e5f243877199fd96bcc842f27a1656ac	createIndex indexName=IDX_GROUP_ATT_BY_NAME_VALUE, tableName=GROUP_ATTRIBUTE		\N	4.33.0	\N	\N	7065933840
20.0.0-12964-supported-dbs-edb-migration	keycloak	META-INF/jpa-changelog-20.0.0.xml	2026-08-18 15:12:20.685541	110	EXECUTED	9:a6b18a8e38062df5793edbe064f4aecd	dropIndex indexName=IDX_GROUP_ATT_BY_NAME_VALUE, tableName=GROUP_ATTRIBUTE; createIndex indexName=IDX_GROUP_ATT_BY_NAME_VALUE, tableName=GROUP_ATTRIBUTE		\N	4.33.0	\N	\N	7065933840
20.0.0-12964-unsupported-dbs	keycloak	META-INF/jpa-changelog-20.0.0.xml	2026-08-18 15:12:20.689786	111	MARK_RAN	9:1a6fcaa85e20bdeae0a9ce49b41946a5	createIndex indexName=IDX_GROUP_ATT_BY_NAME_VALUE, tableName=GROUP_ATTRIBUTE		\N	4.33.0	\N	\N	7065933840
client-attributes-string-accomodation-fixed-pre-drop-index	keycloak	META-INF/jpa-changelog-20.0.0.xml	2026-08-18 15:12:20.695288	112	EXECUTED	9:04baaf56c116ed19951cbc2cca584022	dropIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
client-attributes-string-accomodation-fixed	keycloak	META-INF/jpa-changelog-20.0.0.xml	2026-08-18 15:12:20.700132	113	EXECUTED	9:3f332e13e90739ed0c35b0b25b7822ca	addColumn tableName=CLIENT_ATTRIBUTES; update tableName=CLIENT_ATTRIBUTES; dropColumn columnName=VALUE, tableName=CLIENT_ATTRIBUTES; renameColumn newColumnName=VALUE, oldColumnName=VALUE_NEW, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
client-attributes-string-accomodation-fixed-post-create-index	keycloak	META-INF/jpa-changelog-20.0.0.xml	2026-08-18 15:12:20.702119	114	MARK_RAN	9:bd2bd0fc7768cf0845ac96a8786fa735	createIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
21.0.2-17277	keycloak	META-INF/jpa-changelog-21.0.2.xml	2026-08-18 15:12:20.705821	115	EXECUTED	9:7ee1f7a3fb8f5588f171fb9a6ab623c0	customChange		\N	4.33.0	\N	\N	7065933840
21.1.0-19404	keycloak	META-INF/jpa-changelog-21.1.0.xml	2026-08-18 15:12:20.712018	116	EXECUTED	9:3d7e830b52f33676b9d64f7f2b2ea634	modifyDataType columnName=DECISION_STRATEGY, tableName=RESOURCE_SERVER_POLICY; modifyDataType columnName=LOGIC, tableName=RESOURCE_SERVER_POLICY; modifyDataType columnName=POLICY_ENFORCE_MODE, tableName=RESOURCE_SERVER		\N	4.33.0	\N	\N	7065933840
21.1.0-19404-2	keycloak	META-INF/jpa-changelog-21.1.0.xml	2026-08-18 15:12:20.71497	117	MARK_RAN	9:627d032e3ef2c06c0e1f73d2ae25c26c	addColumn tableName=RESOURCE_SERVER_POLICY; update tableName=RESOURCE_SERVER_POLICY; dropColumn columnName=DECISION_STRATEGY, tableName=RESOURCE_SERVER_POLICY; renameColumn newColumnName=DECISION_STRATEGY, oldColumnName=DECISION_STRATEGY_NEW, tabl...		\N	4.33.0	\N	\N	7065933840
22.0.0-17484-updated	keycloak	META-INF/jpa-changelog-22.0.0.xml	2026-08-18 15:12:20.719154	118	EXECUTED	9:90af0bfd30cafc17b9f4d6eccd92b8b3	customChange		\N	4.33.0	\N	\N	7065933840
23.0.0-12062	keycloak	META-INF/jpa-changelog-23.0.0.xml	2026-08-18 15:12:20.726259	120	EXECUTED	9:2168fbe728fec46ae9baf15bf80927b8	addColumn tableName=COMPONENT_CONFIG; update tableName=COMPONENT_CONFIG; dropColumn columnName=VALUE, tableName=COMPONENT_CONFIG; renameColumn newColumnName=VALUE, oldColumnName=VALUE_NEW, tableName=COMPONENT_CONFIG		\N	4.33.0	\N	\N	7065933840
23.0.0-17258	keycloak	META-INF/jpa-changelog-23.0.0.xml	2026-08-18 15:12:20.730163	121	EXECUTED	9:36506d679a83bbfda85a27ea1864dca8	addColumn tableName=EVENT_ENTITY		\N	4.33.0	\N	\N	7065933840
24.0.0-9758	keycloak	META-INF/jpa-changelog-24.0.0.xml	2026-08-18 15:12:20.821129	122	EXECUTED	9:502c557a5189f600f0f445a9b49ebbce	addColumn tableName=USER_ATTRIBUTE; addColumn tableName=FED_USER_ATTRIBUTE; createIndex indexName=USER_ATTR_LONG_VALUES, tableName=USER_ATTRIBUTE; createIndex indexName=FED_USER_ATTR_LONG_VALUES, tableName=FED_USER_ATTRIBUTE; createIndex indexName...		\N	4.33.0	\N	\N	7065933840
24.0.0-9758-2	keycloak	META-INF/jpa-changelog-24.0.0.xml	2026-08-18 15:12:20.827219	123	EXECUTED	9:bf0fdee10afdf597a987adbf291db7b2	customChange		\N	4.33.0	\N	\N	7065933840
24.0.0-26618-drop-index-if-present	keycloak	META-INF/jpa-changelog-24.0.0.xml	2026-08-18 15:12:20.832875	124	MARK_RAN	9:04baaf56c116ed19951cbc2cca584022	dropIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
24.0.0-26618-reindex	keycloak	META-INF/jpa-changelog-24.0.0.xml	2026-08-18 15:12:20.876477	125	EXECUTED	9:08707c0f0db1cef6b352db03a60edc7f	createIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
24.0.0-26618-edb-migration	keycloak	META-INF/jpa-changelog-24.0.0.xml	2026-08-18 15:12:20.908039	126	EXECUTED	9:2f684b29d414cd47efe3a3599f390741	dropIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES; createIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
24.0.2-27228	keycloak	META-INF/jpa-changelog-24.0.2.xml	2026-08-18 15:12:20.912708	127	EXECUTED	9:eaee11f6b8aa25d2cc6a84fb86fc6238	customChange		\N	4.33.0	\N	\N	7065933840
24.0.2-27967-drop-index-if-present	keycloak	META-INF/jpa-changelog-24.0.2.xml	2026-08-18 15:12:20.914973	128	MARK_RAN	9:04baaf56c116ed19951cbc2cca584022	dropIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
24.0.2-27967-reindex	keycloak	META-INF/jpa-changelog-24.0.2.xml	2026-08-18 15:12:20.917522	129	MARK_RAN	9:d3d977031d431db16e2c181ce49d73e9	createIndex indexName=IDX_CLIENT_ATT_BY_NAME_VALUE, tableName=CLIENT_ATTRIBUTES		\N	4.33.0	\N	\N	7065933840
25.0.0-28265-tables	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:20.922256	130	EXECUTED	9:deda2df035df23388af95bbd36c17cef	addColumn tableName=OFFLINE_USER_SESSION; addColumn tableName=OFFLINE_CLIENT_SESSION		\N	4.33.0	\N	\N	7065933840
25.0.0-28265-index-creation	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:20.941236	131	EXECUTED	9:3e96709818458ae49f3c679ae58d263a	createIndex indexName=IDX_OFFLINE_USS_BY_LAST_SESSION_REFRESH, tableName=OFFLINE_USER_SESSION		\N	4.33.0	\N	\N	7065933840
25.0.0-28265-index-cleanup-uss-createdon	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:20.947033	132	EXECUTED	9:78ab4fc129ed5e8265dbcc3485fba92f	dropIndex indexName=IDX_OFFLINE_USS_CREATEDON, tableName=OFFLINE_USER_SESSION		\N	4.33.0	\N	\N	7065933840
25.0.0-28265-index-cleanup-uss-preload	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:20.953342	133	EXECUTED	9:de5f7c1f7e10994ed8b62e621d20eaab	dropIndex indexName=IDX_OFFLINE_USS_PRELOAD, tableName=OFFLINE_USER_SESSION		\N	4.33.0	\N	\N	7065933840
25.0.0-28265-index-cleanup-uss-by-usersess	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:20.959627	134	EXECUTED	9:6eee220d024e38e89c799417ec33667f	dropIndex indexName=IDX_OFFLINE_USS_BY_USERSESS, tableName=OFFLINE_USER_SESSION		\N	4.33.0	\N	\N	7065933840
25.0.0-28265-index-cleanup-css-preload	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:20.965987	135	EXECUTED	9:5411d2fb2891d3e8d63ddb55dfa3c0c9	dropIndex indexName=IDX_OFFLINE_CSS_PRELOAD, tableName=OFFLINE_CLIENT_SESSION		\N	4.33.0	\N	\N	7065933840
25.0.0-28265-index-2-mysql	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:20.968028	136	MARK_RAN	9:b7ef76036d3126bb83c2423bf4d449d6	createIndex indexName=IDX_OFFLINE_USS_BY_BROKER_SESSION_ID, tableName=OFFLINE_USER_SESSION		\N	4.33.0	\N	\N	7065933840
25.0.0-28265-index-2-not-mysql	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:20.99152	137	EXECUTED	9:23396cf51ab8bc1ae6f0cac7f9f6fcf7	createIndex indexName=IDX_OFFLINE_USS_BY_BROKER_SESSION_ID, tableName=OFFLINE_USER_SESSION		\N	4.33.0	\N	\N	7065933840
25.0.0-org	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:20.999834	138	EXECUTED	9:5c859965c2c9b9c72136c360649af157	createTable tableName=ORG; addUniqueConstraint constraintName=UK_ORG_NAME, tableName=ORG; addUniqueConstraint constraintName=UK_ORG_GROUP, tableName=ORG; createTable tableName=ORG_DOMAIN		\N	4.33.0	\N	\N	7065933840
unique-consentuser	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:21.007401	139	EXECUTED	9:5857626a2ea8767e9a6c66bf3a2cb32f	customChange; dropUniqueConstraint constraintName=UK_JKUWUVD56ONTGSUHOGM8UEWRT, tableName=USER_CONSENT; addUniqueConstraint constraintName=UK_LOCAL_CONSENT, tableName=USER_CONSENT; addUniqueConstraint constraintName=UK_EXTERNAL_CONSENT, tableName=...		\N	4.33.0	\N	\N	7065933840
unique-consentuser-edb-migration	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:21.014082	140	MARK_RAN	9:5857626a2ea8767e9a6c66bf3a2cb32f	customChange; dropUniqueConstraint constraintName=UK_JKUWUVD56ONTGSUHOGM8UEWRT, tableName=USER_CONSENT; addUniqueConstraint constraintName=UK_LOCAL_CONSENT, tableName=USER_CONSENT; addUniqueConstraint constraintName=UK_EXTERNAL_CONSENT, tableName=...		\N	4.33.0	\N	\N	7065933840
unique-consentuser-mysql	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:21.017083	141	MARK_RAN	9:b79478aad5adaa1bc428e31563f55e8e	customChange; dropUniqueConstraint constraintName=UK_JKUWUVD56ONTGSUHOGM8UEWRT, tableName=USER_CONSENT; addUniqueConstraint constraintName=UK_LOCAL_CONSENT, tableName=USER_CONSENT; addUniqueConstraint constraintName=UK_EXTERNAL_CONSENT, tableName=...		\N	4.33.0	\N	\N	7065933840
25.0.0-28861-index-creation	keycloak	META-INF/jpa-changelog-25.0.0.xml	2026-08-18 15:12:21.063253	142	EXECUTED	9:b9acb58ac958d9ada0fe12a5d4794ab1	createIndex indexName=IDX_PERM_TICKET_REQUESTER, tableName=RESOURCE_SERVER_PERM_TICKET; createIndex indexName=IDX_PERM_TICKET_OWNER, tableName=RESOURCE_SERVER_PERM_TICKET		\N	4.33.0	\N	\N	7065933840
26.0.0-org-alias	keycloak	META-INF/jpa-changelog-26.0.0.xml	2026-08-18 15:12:21.073336	143	EXECUTED	9:6ef7d63e4412b3c2d66ed179159886a4	addColumn tableName=ORG; update tableName=ORG; addNotNullConstraint columnName=ALIAS, tableName=ORG; addUniqueConstraint constraintName=UK_ORG_ALIAS, tableName=ORG		\N	4.33.0	\N	\N	7065933840
26.0.0-org-group	keycloak	META-INF/jpa-changelog-26.0.0.xml	2026-08-18 15:12:21.080407	144	EXECUTED	9:da8e8087d80ef2ace4f89d8c5b9ca223	addColumn tableName=KEYCLOAK_GROUP; update tableName=KEYCLOAK_GROUP; addNotNullConstraint columnName=TYPE, tableName=KEYCLOAK_GROUP; customChange		\N	4.33.0	\N	\N	7065933840
26.0.0-org-indexes	keycloak	META-INF/jpa-changelog-26.0.0.xml	2026-08-18 15:12:21.103821	145	EXECUTED	9:79b05dcd610a8c7f25ec05135eec0857	createIndex indexName=IDX_ORG_DOMAIN_ORG_ID, tableName=ORG_DOMAIN		\N	4.33.0	\N	\N	7065933840
26.0.0-org-group-membership	keycloak	META-INF/jpa-changelog-26.0.0.xml	2026-08-18 15:12:21.10968	146	EXECUTED	9:a6ace2ce583a421d89b01ba2a28dc2d4	addColumn tableName=USER_GROUP_MEMBERSHIP; update tableName=USER_GROUP_MEMBERSHIP; addNotNullConstraint columnName=MEMBERSHIP_TYPE, tableName=USER_GROUP_MEMBERSHIP		\N	4.33.0	\N	\N	7065933840
31296-persist-revoked-access-tokens	keycloak	META-INF/jpa-changelog-26.0.0.xml	2026-08-18 15:12:21.116425	147	EXECUTED	9:64ef94489d42a358e8304b0e245f0ed4	createTable tableName=REVOKED_TOKEN; addPrimaryKey constraintName=CONSTRAINT_RT, tableName=REVOKED_TOKEN		\N	4.33.0	\N	\N	7065933840
31725-index-persist-revoked-access-tokens	keycloak	META-INF/jpa-changelog-26.0.0.xml	2026-08-18 15:12:21.144311	148	EXECUTED	9:b994246ec2bf7c94da881e1d28782c7b	createIndex indexName=IDX_REV_TOKEN_ON_EXPIRE, tableName=REVOKED_TOKEN		\N	4.33.0	\N	\N	7065933840
26.0.0-idps-for-login	keycloak	META-INF/jpa-changelog-26.0.0.xml	2026-08-18 15:12:21.203372	149	EXECUTED	9:51f5fffadf986983d4bd59582c6c1604	addColumn tableName=IDENTITY_PROVIDER; createIndex indexName=IDX_IDP_REALM_ORG, tableName=IDENTITY_PROVIDER; createIndex indexName=IDX_IDP_FOR_LOGIN, tableName=IDENTITY_PROVIDER; customChange		\N	4.33.0	\N	\N	7065933840
26.0.0-32583-drop-redundant-index-on-client-session	keycloak	META-INF/jpa-changelog-26.0.0.xml	2026-08-18 15:12:21.214698	150	EXECUTED	9:24972d83bf27317a055d234187bb4af9	dropIndex indexName=IDX_US_SESS_ID_ON_CL_SESS, tableName=OFFLINE_CLIENT_SESSION		\N	4.33.0	\N	\N	7065933840
26.0.0.32582-remove-tables-user-session-user-session-note-and-client-session	keycloak	META-INF/jpa-changelog-26.0.0.xml	2026-08-18 15:12:21.223463	151	EXECUTED	9:febdc0f47f2ed241c59e60f58c3ceea5	dropTable tableName=CLIENT_SESSION_ROLE; dropTable tableName=CLIENT_SESSION_NOTE; dropTable tableName=CLIENT_SESSION_PROT_MAPPER; dropTable tableName=CLIENT_SESSION_AUTH_STATUS; dropTable tableName=CLIENT_USER_SESSION_NOTE; dropTable tableName=CLI...		\N	4.33.0	\N	\N	7065933840
26.0.0-33201-org-redirect-url	keycloak	META-INF/jpa-changelog-26.0.0.xml	2026-08-18 15:12:21.227389	152	EXECUTED	9:4d0e22b0ac68ebe9794fa9cb752ea660	addColumn tableName=ORG		\N	4.33.0	\N	\N	7065933840
29399-jdbc-ping-default	keycloak	META-INF/jpa-changelog-26.1.0.xml	2026-08-18 15:12:21.233279	153	EXECUTED	9:007dbe99d7203fca403b89d4edfdf21e	createTable tableName=JGROUPS_PING; addPrimaryKey constraintName=CONSTRAINT_JGROUPS_PING, tableName=JGROUPS_PING		\N	4.33.0	\N	\N	7065933840
26.1.0-34013	keycloak	META-INF/jpa-changelog-26.1.0.xml	2026-08-18 15:12:21.238673	154	EXECUTED	9:e6b686a15759aef99a6d758a5c4c6a26	addColumn tableName=ADMIN_EVENT_ENTITY		\N	4.33.0	\N	\N	7065933840
26.1.0-34380	keycloak	META-INF/jpa-changelog-26.1.0.xml	2026-08-18 15:12:21.242503	155	EXECUTED	9:ac8b9edb7c2b6c17a1c7a11fcf5ccf01	dropTable tableName=USERNAME_LOGIN_FAILURE		\N	4.33.0	\N	\N	7065933840
26.2.0-36750	keycloak	META-INF/jpa-changelog-26.2.0.xml	2026-08-18 15:12:21.248972	156	EXECUTED	9:b49ce951c22f7eb16480ff085640a33a	createTable tableName=SERVER_CONFIG		\N	4.33.0	\N	\N	7065933840
26.2.0-26106	keycloak	META-INF/jpa-changelog-26.2.0.xml	2026-08-18 15:12:21.252865	157	EXECUTED	9:b5877d5dab7d10ff3a9d209d7beb6680	addColumn tableName=CREDENTIAL		\N	4.33.0	\N	\N	7065933840
26.2.6-39866-duplicate	keycloak	META-INF/jpa-changelog-26.2.6.xml	2026-08-18 15:12:21.256591	158	EXECUTED	9:1dc67ccee24f30331db2cba4f372e40e	customChange		\N	4.33.0	\N	\N	7065933840
26.2.6-39866-uk	keycloak	META-INF/jpa-changelog-26.2.6.xml	2026-08-18 15:12:21.261197	159	EXECUTED	9:b70b76f47210cf0a5f4ef0e219eac7cd	addUniqueConstraint constraintName=UK_MIGRATION_VERSION, tableName=MIGRATION_MODEL		\N	4.33.0	\N	\N	7065933840
26.2.6-40088-duplicate	keycloak	META-INF/jpa-changelog-26.2.6.xml	2026-08-18 15:12:21.265152	160	EXECUTED	9:cc7e02ed69ab31979afb1982f9670e8f	customChange		\N	4.33.0	\N	\N	7065933840
26.2.6-40088-uk	keycloak	META-INF/jpa-changelog-26.2.6.xml	2026-08-18 15:12:21.27015	161	EXECUTED	9:5bb848128da7bc4595cc507383325241	addUniqueConstraint constraintName=UK_MIGRATION_UPDATE_TIME, tableName=MIGRATION_MODEL		\N	4.33.0	\N	\N	7065933840
26.3.0-groups-description	keycloak	META-INF/jpa-changelog-26.3.0.xml	2026-08-18 15:12:21.276521	162	EXECUTED	9:e1a3c05574326fb5b246b73b9a4c4d49	addColumn tableName=KEYCLOAK_GROUP		\N	4.33.0	\N	\N	7065933840
26.4.0-40933-saml-encryption-attributes	keycloak	META-INF/jpa-changelog-26.4.0.xml	2026-08-18 15:12:21.280944	163	EXECUTED	9:7e9eaba362ca105efdda202303a4fe49	customChange		\N	4.33.0	\N	\N	7065933840
26.4.0-51321	keycloak	META-INF/jpa-changelog-26.4.0.xml	2026-08-18 15:12:21.324681	164	EXECUTED	9:34bab2bc56f75ffd7e347c580874e306	createIndex indexName=IDX_EVENT_ENTITY_USER_ID_TYPE, tableName=EVENT_ENTITY		\N	4.33.0	\N	\N	7065933840
40343-workflow-state-table	keycloak	META-INF/jpa-changelog-26.4.0.xml	2026-08-18 15:12:21.397631	165	EXECUTED	9:ed3ab4723ceed210e5b5e60ac4562106	createTable tableName=WORKFLOW_STATE; addPrimaryKey constraintName=PK_WORKFLOW_STATE, tableName=WORKFLOW_STATE; addUniqueConstraint constraintName=UQ_WORKFLOW_RESOURCE, tableName=WORKFLOW_STATE; createIndex indexName=IDX_WORKFLOW_STATE_STEP, table...		\N	4.33.0	\N	\N	7065933840
26.5.0-index-offline-css-by-client	keycloak	META-INF/jpa-changelog-26.5.0.xml	2026-08-18 15:12:21.427966	166	EXECUTED	9:383e981ce95d16e32af757b7998820f7	createIndex indexName=IDX_OFFLINE_CSS_BY_CLIENT, tableName=OFFLINE_CLIENT_SESSION		\N	4.33.0	\N	\N	7065933840
26.5.0-index-offline-css-by-client-storage-provider	keycloak	META-INF/jpa-changelog-26.5.0.xml	2026-08-18 15:12:21.463383	167	EXECUTED	9:f5bc200e6fa7d7e483854dee535ca425	createIndex indexName=IDX_OFFLINE_CSS_BY_CLIENT_STORAGE_PROVIDER, tableName=OFFLINE_CLIENT_SESSION		\N	4.33.0	\N	\N	7065933840
\.


ALTER TABLE public.databasechangelog ENABLE TRIGGER ALL;

--
-- Data for Name: databasechangeloglock; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.databasechangeloglock DISABLE TRIGGER ALL;

COPY public.databasechangeloglock (id, locked, lockgranted, lockedby) FROM stdin;
1	f	\N	\N
1000	f	\N	\N
\.


ALTER TABLE public.databasechangeloglock ENABLE TRIGGER ALL;

--
-- Data for Name: default_client_scope; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.default_client_scope DISABLE TRIGGER ALL;

COPY public.default_client_scope (realm_id, scope_id, default_scope) FROM stdin;
c98e4221-f981-4c44-9583-8ea686d3acbc	9bd38d57-bb1d-4c77-bb51-2c33e8909563	f
c98e4221-f981-4c44-9583-8ea686d3acbc	8f4b8c25-349e-4903-9bbb-77de5c2467ba	t
c98e4221-f981-4c44-9583-8ea686d3acbc	ccaf2046-8910-43ad-ae96-a991a972081a	t
c98e4221-f981-4c44-9583-8ea686d3acbc	9a9eb3d9-f9a3-458c-a908-69abea406ee2	t
c98e4221-f981-4c44-9583-8ea686d3acbc	cbda9010-d499-47f5-8c99-b01450b71016	t
c98e4221-f981-4c44-9583-8ea686d3acbc	2f8a647c-1779-46e6-9ed1-339b588ca7c4	f
c98e4221-f981-4c44-9583-8ea686d3acbc	205cd861-8ec1-4ffb-83b5-6182aab8a71e	f
c98e4221-f981-4c44-9583-8ea686d3acbc	21fe74ec-f2b2-4db8-a265-f93d5c13799a	t
c98e4221-f981-4c44-9583-8ea686d3acbc	534ca9a6-a03a-4d7a-8a98-dcc38ef21037	t
c98e4221-f981-4c44-9583-8ea686d3acbc	bba6e605-d173-474e-acda-e11466edb849	f
c98e4221-f981-4c44-9583-8ea686d3acbc	00a1f346-1fec-49df-babc-d4e8bd08f153	t
c98e4221-f981-4c44-9583-8ea686d3acbc	05daeb35-99d4-4e2b-a950-58d5d6216c6d	t
c98e4221-f981-4c44-9583-8ea686d3acbc	29d30eff-1b4e-4329-b636-3d7362d07bb9	f
blcks	1d2a65ca-d611-4dc8-a7b9-a8e1133ceae2	f
blcks	0f037268-a24f-4da2-ae35-4a840f3fa4b0	t
blcks	285fa1c7-9e6a-4a45-9ba6-ca1817ed2b8d	t
blcks	90548b2e-b1e2-4395-88d9-d528657112cb	t
blcks	a8843709-650d-4c4a-8193-c35b6b8c47c1	t
blcks	e4058d2c-2223-4005-b35e-437bf0a30bf3	f
blcks	665919e0-e18b-4807-a013-ace17d283230	f
blcks	75af72de-20c4-47c3-be8d-9042267b8d84	t
blcks	59c52a83-00cf-4405-a300-d92b1c1fbf7d	t
blcks	9c443629-40d6-4507-abe9-0d0712226f01	f
blcks	b91469fc-6d25-428c-a1dd-265c66ff4381	t
blcks	ff3b61c3-a6f5-4045-978d-a5329c7a3116	t
blcks	1600f974-e913-47a4-9ee4-8cde37ef4063	f
\.


ALTER TABLE public.default_client_scope ENABLE TRIGGER ALL;

--
-- Data for Name: event_entity; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.event_entity DISABLE TRIGGER ALL;

COPY public.event_entity (id, client_id, details_json, error, ip_address, realm_id, session_id, event_time, type, user_id, details_json_long_value) FROM stdin;
\.


ALTER TABLE public.event_entity ENABLE TRIGGER ALL;

--
-- Data for Name: fed_user_attribute; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.fed_user_attribute DISABLE TRIGGER ALL;

COPY public.fed_user_attribute (id, name, user_id, realm_id, storage_provider_id, value, long_value_hash, long_value_hash_lower_case, long_value) FROM stdin;
\.


ALTER TABLE public.fed_user_attribute ENABLE TRIGGER ALL;

--
-- Data for Name: fed_user_consent; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.fed_user_consent DISABLE TRIGGER ALL;

COPY public.fed_user_consent (id, client_id, user_id, realm_id, storage_provider_id, created_date, last_updated_date, client_storage_provider, external_client_id) FROM stdin;
\.


ALTER TABLE public.fed_user_consent ENABLE TRIGGER ALL;

--
-- Data for Name: fed_user_consent_cl_scope; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.fed_user_consent_cl_scope DISABLE TRIGGER ALL;

COPY public.fed_user_consent_cl_scope (user_consent_id, scope_id) FROM stdin;
\.


ALTER TABLE public.fed_user_consent_cl_scope ENABLE TRIGGER ALL;

--
-- Data for Name: fed_user_credential; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.fed_user_credential DISABLE TRIGGER ALL;

COPY public.fed_user_credential (id, salt, type, created_date, user_id, realm_id, storage_provider_id, user_label, secret_data, credential_data, priority) FROM stdin;
\.


ALTER TABLE public.fed_user_credential ENABLE TRIGGER ALL;

--
-- Data for Name: fed_user_group_membership; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.fed_user_group_membership DISABLE TRIGGER ALL;

COPY public.fed_user_group_membership (group_id, user_id, realm_id, storage_provider_id) FROM stdin;
\.


ALTER TABLE public.fed_user_group_membership ENABLE TRIGGER ALL;

--
-- Data for Name: fed_user_required_action; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.fed_user_required_action DISABLE TRIGGER ALL;

COPY public.fed_user_required_action (required_action, user_id, realm_id, storage_provider_id) FROM stdin;
\.


ALTER TABLE public.fed_user_required_action ENABLE TRIGGER ALL;

--
-- Data for Name: fed_user_role_mapping; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.fed_user_role_mapping DISABLE TRIGGER ALL;

COPY public.fed_user_role_mapping (role_id, user_id, realm_id, storage_provider_id) FROM stdin;
\.


ALTER TABLE public.fed_user_role_mapping ENABLE TRIGGER ALL;

--
-- Data for Name: federated_identity; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.federated_identity DISABLE TRIGGER ALL;

COPY public.federated_identity (identity_provider, realm_id, federated_user_id, federated_username, token, user_id) FROM stdin;
\.


ALTER TABLE public.federated_identity ENABLE TRIGGER ALL;

--
-- Data for Name: federated_user; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.federated_user DISABLE TRIGGER ALL;

COPY public.federated_user (id, storage_provider_id, realm_id) FROM stdin;
\.


ALTER TABLE public.federated_user ENABLE TRIGGER ALL;

--
-- Data for Name: keycloak_group; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.keycloak_group DISABLE TRIGGER ALL;

COPY public.keycloak_group (id, name, parent_group, realm_id, type, description) FROM stdin;
9867a51d-937a-4fe7-a20e-a82fedb33956	tenant1	 	blcks	0	\N
\.


ALTER TABLE public.keycloak_group ENABLE TRIGGER ALL;

--
-- Data for Name: group_attribute; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.group_attribute DISABLE TRIGGER ALL;

COPY public.group_attribute (id, name, value, group_id) FROM stdin;
76c5eabb-e660-475c-9567-89636a13be28	blcks.de/tenant-name	tenant1	9867a51d-937a-4fe7-a20e-a82fedb33956
aeccdc13-d634-4406-bcbc-8d555c277b85	blcks.de/tenant-resource-id	5dxqfuhliraf	9867a51d-937a-4fe7-a20e-a82fedb33956
\.


ALTER TABLE public.group_attribute ENABLE TRIGGER ALL;

--
-- Data for Name: group_role_mapping; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.group_role_mapping DISABLE TRIGGER ALL;

COPY public.group_role_mapping (role_id, group_id) FROM stdin;
\.


ALTER TABLE public.group_role_mapping ENABLE TRIGGER ALL;

--
-- Data for Name: identity_provider; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.identity_provider DISABLE TRIGGER ALL;

COPY public.identity_provider (internal_id, enabled, provider_alias, provider_id, store_token, authenticate_by_default, realm_id, add_token_role, trust_email, first_broker_login_flow_id, post_broker_login_flow_id, provider_display_name, link_only, organization_id, hide_on_login) FROM stdin;
\.


ALTER TABLE public.identity_provider ENABLE TRIGGER ALL;

--
-- Data for Name: identity_provider_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.identity_provider_config DISABLE TRIGGER ALL;

COPY public.identity_provider_config (identity_provider_id, value, name) FROM stdin;
\.


ALTER TABLE public.identity_provider_config ENABLE TRIGGER ALL;

--
-- Data for Name: identity_provider_mapper; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.identity_provider_mapper DISABLE TRIGGER ALL;

COPY public.identity_provider_mapper (id, name, idp_alias, idp_mapper_name, realm_id) FROM stdin;
\.


ALTER TABLE public.identity_provider_mapper ENABLE TRIGGER ALL;

--
-- Data for Name: idp_mapper_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.idp_mapper_config DISABLE TRIGGER ALL;

COPY public.idp_mapper_config (idp_mapper_id, value, name) FROM stdin;
\.


ALTER TABLE public.idp_mapper_config ENABLE TRIGGER ALL;

--
-- Data for Name: jgroups_ping; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.jgroups_ping DISABLE TRIGGER ALL;

COPY public.jgroups_ping (address, name, cluster_name, ip, coord) FROM stdin;
\.


ALTER TABLE public.jgroups_ping ENABLE TRIGGER ALL;

--
-- Data for Name: migration_model; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.migration_model DISABLE TRIGGER ALL;

COPY public.migration_model (id, version, update_time) FROM stdin;
l5yni	26.4.7	1787065942
\.


ALTER TABLE public.migration_model ENABLE TRIGGER ALL;

--
-- Data for Name: offline_client_session; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.offline_client_session DISABLE TRIGGER ALL;

COPY public.offline_client_session (user_session_id, client_id, offline_flag, "timestamp", data, client_storage_provider, external_client_id, version) FROM stdin;
a0a98366-c1d9-a2b7-d846-db18086aa258	7ad3f84e-795d-4659-84d1-3756ae45610b	0	1787065948	{"authMethod":"openid-connect","notes":{"clientId":"7ad3f84e-795d-4659-84d1-3756ae45610b","userSessionStartedAt":"1787065948","iss":"http://localhost:8081/realms/master","startedAt":"1787065948","level-of-authentication":"-1"}}	local	local	0
a63d9f6b-f34f-b771-e215-445b70c34339	7ad3f84e-795d-4659-84d1-3756ae45610b	0	1787065948	{"authMethod":"openid-connect","notes":{"clientId":"7ad3f84e-795d-4659-84d1-3756ae45610b","userSessionStartedAt":"1787065948","iss":"http://localhost:8081/realms/master","startedAt":"1787065948","level-of-authentication":"-1"}}	local	local	0
3fc9612f-152d-b3ef-53d5-01c9d03bb281	7ad3f84e-795d-4659-84d1-3756ae45610b	0	1787065949	{"authMethod":"openid-connect","notes":{"clientId":"7ad3f84e-795d-4659-84d1-3756ae45610b","userSessionStartedAt":"1787065949","iss":"http://localhost:8081/realms/master","startedAt":"1787065949","level-of-authentication":"-1"}}	local	local	0
3abc71f5-e5ee-e8a3-35bf-f02a6d867339	7ad3f84e-795d-4659-84d1-3756ae45610b	0	1787066006	{"authMethod":"openid-connect","notes":{"clientId":"7ad3f84e-795d-4659-84d1-3756ae45610b","userSessionStartedAt":"1787066006","iss":"http://localhost:8081/realms/master","startedAt":"1787066006","level-of-authentication":"-1"}}	local	local	0
01c564b0-1b7f-89b1-4982-ac5428184d5f	6793fcc4-2de6-4a58-962e-37fff70550af	0	1787066443	{"authMethod":"openid-connect","redirectUri":"http://localhost:4200/silent-check-sso.html","notes":{"clientId":"6793fcc4-2de6-4a58-962e-37fff70550af","iss":"http://localhost:8081/realms/blcks","startedAt":"1787066443","response_type":"code","level-of-authentication":"-1","code_challenge_method":"S256","nonce":"24a88ca4-ec6d-47dd-812d-163df54ed00b","response_mode":"fragment","scope":"openid","userSessionStartedAt":"1787066443","redirect_uri":"http://localhost:4200/silent-check-sso.html","state":"6738e585-6281-480e-a4ba-b992702c9506","code_challenge":"l1G3wdhHXQ43bOhfseeAdLCOovcoRA_1pjWXqF_KJI0","prompt":"none","SSO_AUTH":"true"}}	local	local	2
f620277a-3c6d-35d3-d658-cf794a6cf1d3	6793fcc4-2de6-4a58-962e-37fff70550af	0	1787066447	{"authMethod":"openid-connect","redirectUri":"http://localhost:4200/","notes":{"clientId":"6793fcc4-2de6-4a58-962e-37fff70550af","iss":"http://localhost:8081/realms/blcks","startedAt":"1787066447","response_type":"code","level-of-authentication":"-1","code_challenge_method":"S256","nonce":"c170eb61-e7e2-45f6-b831-c4b005b4d6c5","response_mode":"fragment","scope":"openid","userSessionStartedAt":"1787066447","redirect_uri":"http://localhost:4200/","state":"072d646d-7c93-4d21-8ad2-e653566f5a17","code_challenge":"v2z8sT8xRsHwnQrA-spjrxjbEeXLI1eehnHSdhW4Prg"}}	local	local	0
\.


ALTER TABLE public.offline_client_session ENABLE TRIGGER ALL;

--
-- Data for Name: offline_user_session; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.offline_user_session DISABLE TRIGGER ALL;

COPY public.offline_user_session (user_session_id, user_id, realm_id, created_on, offline_flag, data, last_session_refresh, broker_session_id, version) FROM stdin;
a0a98366-c1d9-a2b7-d846-db18086aa258	1eb35882-1e71-4f50-a612-a391c0493be3	c98e4221-f981-4c44-9583-8ea686d3acbc	1787065948	0	{"ipAddress":"172.18.0.1","authMethod":"openid-connect","rememberMe":false,"started":0,"notes":{"KC_DEVICE_NOTE":"eyJpcEFkZHJlc3MiOiIxNzIuMTguMC4xIiwib3MiOiJPdGhlciIsIm9zVmVyc2lvbiI6IlVua25vd24iLCJicm93c2VyIjoiT3RoZXIvVW5rbm93biIsImRldmljZSI6Ik90aGVyIiwibGFzdEFjY2VzcyI6MCwibW9iaWxlIjpmYWxzZX0=","authenticators-completed":"{\\"af1396a1-1baf-443c-9dd1-733f4dd0fdba\\":1787065948,\\"757dd930-70bd-4503-b437-e9e4b9242ea3\\":1787065948}"},"state":"LOGGED_IN"}	1787065948	\N	0
a63d9f6b-f34f-b771-e215-445b70c34339	1eb35882-1e71-4f50-a612-a391c0493be3	c98e4221-f981-4c44-9583-8ea686d3acbc	1787065948	0	{"ipAddress":"172.18.0.1","authMethod":"openid-connect","rememberMe":false,"started":0,"notes":{"KC_DEVICE_NOTE":"eyJpcEFkZHJlc3MiOiIxNzIuMTguMC4xIiwib3MiOiJPdGhlciIsIm9zVmVyc2lvbiI6IlVua25vd24iLCJicm93c2VyIjoiT3RoZXIvVW5rbm93biIsImRldmljZSI6Ik90aGVyIiwibGFzdEFjY2VzcyI6MCwibW9iaWxlIjpmYWxzZX0=","authenticators-completed":"{\\"af1396a1-1baf-443c-9dd1-733f4dd0fdba\\":1787065948,\\"757dd930-70bd-4503-b437-e9e4b9242ea3\\":1787065948}"},"state":"LOGGED_IN"}	1787065948	\N	0
3fc9612f-152d-b3ef-53d5-01c9d03bb281	1eb35882-1e71-4f50-a612-a391c0493be3	c98e4221-f981-4c44-9583-8ea686d3acbc	1787065949	0	{"ipAddress":"172.18.0.1","authMethod":"openid-connect","rememberMe":false,"started":0,"notes":{"KC_DEVICE_NOTE":"eyJpcEFkZHJlc3MiOiIxNzIuMTguMC4xIiwib3MiOiJPdGhlciIsIm9zVmVyc2lvbiI6IlVua25vd24iLCJicm93c2VyIjoiT3RoZXIvVW5rbm93biIsImRldmljZSI6Ik90aGVyIiwibGFzdEFjY2VzcyI6MCwibW9iaWxlIjpmYWxzZX0=","authenticators-completed":"{\\"af1396a1-1baf-443c-9dd1-733f4dd0fdba\\":1787065949,\\"757dd930-70bd-4503-b437-e9e4b9242ea3\\":1787065949}"},"state":"LOGGED_IN"}	1787065949	\N	0
3abc71f5-e5ee-e8a3-35bf-f02a6d867339	1eb35882-1e71-4f50-a612-a391c0493be3	c98e4221-f981-4c44-9583-8ea686d3acbc	1787066006	0	{"ipAddress":"172.18.0.1","authMethod":"openid-connect","rememberMe":false,"started":0,"notes":{"KC_DEVICE_NOTE":"eyJpcEFkZHJlc3MiOiIxNzIuMTguMC4xIiwib3MiOiJPdGhlciIsIm9zVmVyc2lvbiI6IlVua25vd24iLCJicm93c2VyIjoiQXBhY2hlLUh0dHBDbGllbnQvNC41LjE0IiwiZGV2aWNlIjoiT3RoZXIiLCJsYXN0QWNjZXNzIjowLCJtb2JpbGUiOmZhbHNlfQ==","authenticators-completed":"{\\"af1396a1-1baf-443c-9dd1-733f4dd0fdba\\":1787066006,\\"757dd930-70bd-4503-b437-e9e4b9242ea3\\":1787066006}"},"state":"LOGGED_IN"}	1787066006	\N	0
01c564b0-1b7f-89b1-4982-ac5428184d5f	e7d1205f-eaa8-426f-b2c0-1aa3e3017ed2	blcks	1787066443	0	{"ipAddress":"172.18.0.1","authMethod":"openid-connect","rememberMe":false,"started":0,"notes":{"KC_DEVICE_NOTE":"eyJpcEFkZHJlc3MiOiIxNzIuMTguMC4xIiwib3MiOiJMaW51eCIsIm9zVmVyc2lvbiI6IlVua25vd24iLCJicm93c2VyIjoiSGVhZGxlc3NDaHJvbWUvMTQ5LjAuNzgyNyIsImRldmljZSI6Ik90aGVyIiwibGFzdEFjY2VzcyI6MCwibW9iaWxlIjpmYWxzZX0=","AUTH_TIME":"1787066443","authenticators-completed":"{\\"253579e6-eed1-495b-bec9-f1ae4d6f2a50\\":1787066443,\\"3f17c0ce-1aee-4730-a6ad-580717fba14b\\":1787066443}"},"state":"LOGGED_IN"}	1787066443	\N	1
f620277a-3c6d-35d3-d658-cf794a6cf1d3	e7d1205f-eaa8-426f-b2c0-1aa3e3017ed2	blcks	1787066447	0	{"ipAddress":"172.18.0.1","authMethod":"openid-connect","rememberMe":false,"started":0,"notes":{"KC_DEVICE_NOTE":"eyJpcEFkZHJlc3MiOiIxNzIuMTguMC4xIiwib3MiOiJMaW51eCIsIm9zVmVyc2lvbiI6IlVua25vd24iLCJicm93c2VyIjoiRmlyZWZveC8xNTMuMCIsImRldmljZSI6Ik90aGVyIiwibGFzdEFjY2VzcyI6MCwibW9iaWxlIjpmYWxzZX0=","AUTH_TIME":"1787066447","authenticators-completed":"{\\"253579e6-eed1-495b-bec9-f1ae4d6f2a50\\":1787066447}"},"state":"LOGGED_IN"}	1787066447	\N	0
\.


ALTER TABLE public.offline_user_session ENABLE TRIGGER ALL;

--
-- Data for Name: org; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.org DISABLE TRIGGER ALL;

COPY public.org (id, enabled, realm_id, group_id, name, description, alias, redirect_url) FROM stdin;
\.


ALTER TABLE public.org ENABLE TRIGGER ALL;

--
-- Data for Name: org_domain; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.org_domain DISABLE TRIGGER ALL;

COPY public.org_domain (id, name, verified, org_id) FROM stdin;
\.


ALTER TABLE public.org_domain ENABLE TRIGGER ALL;

--
-- Data for Name: policy_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.policy_config DISABLE TRIGGER ALL;

COPY public.policy_config (policy_id, name, value) FROM stdin;
\.


ALTER TABLE public.policy_config ENABLE TRIGGER ALL;

--
-- Data for Name: protocol_mapper; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.protocol_mapper DISABLE TRIGGER ALL;

COPY public.protocol_mapper (id, name, protocol, protocol_mapper_name, client_id, client_scope_id) FROM stdin;
ec3204df-1b41-4e4e-b378-af8bf0124f73	audience resolve	openid-connect	oidc-audience-resolve-mapper	787040eb-71ba-485d-9a40-f942f6761baf	\N
b61d4ba2-1663-4361-a128-80c6e6538c46	locale	openid-connect	oidc-usermodel-attribute-mapper	8205c0a6-60b1-41fe-acec-1c1ba5098159	\N
7870f20e-351d-4b25-bfae-b970ba8fcd18	role list	saml	saml-role-list-mapper	\N	8f4b8c25-349e-4903-9bbb-77de5c2467ba
30507621-6262-4397-b813-54118bf4fcbb	organization	saml	saml-organization-membership-mapper	\N	ccaf2046-8910-43ad-ae96-a991a972081a
48d90ac0-653b-4a95-8213-0331108423eb	full name	openid-connect	oidc-full-name-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
23bc6650-db97-447a-863e-cc6ee9c5c794	family name	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
f91a2578-2877-46c1-8337-682110a041af	given name	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
dccc6375-5073-40e7-aa04-4ff8b5e17a3f	middle name	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
0916738a-72a7-4ba4-843a-916adaf03c8a	nickname	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
5e0d63d2-c3bc-4b03-b729-78f22359b47d	username	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
5219767d-05d9-4038-a4f0-ba324bf57671	profile	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
e86fdb8f-83cb-49d9-9f22-e3dc775098f9	picture	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
659bcc5e-e760-4dad-9f0c-de272ec06322	website	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
26104c86-2adf-479b-9e71-113d770cc4bb	gender	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
1c3edea1-2fe9-4c2e-b8ea-2cee84b0d598	birthdate	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
046fff3b-1023-4b85-8c1c-47a7c757ffce	zoneinfo	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
a0b777e5-7a3e-4550-8dc0-47920b297804	locale	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
69d39419-8e56-4030-b8f3-c362f6461ba8	updated at	openid-connect	oidc-usermodel-attribute-mapper	\N	9a9eb3d9-f9a3-458c-a908-69abea406ee2
177a2006-f164-414c-a61e-146cbd83562a	email	openid-connect	oidc-usermodel-attribute-mapper	\N	cbda9010-d499-47f5-8c99-b01450b71016
391425ec-6d53-4e30-98a4-910f404fe349	email verified	openid-connect	oidc-usermodel-property-mapper	\N	cbda9010-d499-47f5-8c99-b01450b71016
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	address	openid-connect	oidc-address-mapper	\N	2f8a647c-1779-46e6-9ed1-339b588ca7c4
18108b53-a5b1-4a89-b9fc-04b2780802d5	phone number	openid-connect	oidc-usermodel-attribute-mapper	\N	205cd861-8ec1-4ffb-83b5-6182aab8a71e
90a4a114-5684-407c-87ea-1aed9095230e	phone number verified	openid-connect	oidc-usermodel-attribute-mapper	\N	205cd861-8ec1-4ffb-83b5-6182aab8a71e
a58ab5f0-3d53-4305-8ba6-4b310a9b9de1	realm roles	openid-connect	oidc-usermodel-realm-role-mapper	\N	21fe74ec-f2b2-4db8-a265-f93d5c13799a
63e32133-cf94-4f8b-8b4b-a9ed5cb2ac17	client roles	openid-connect	oidc-usermodel-client-role-mapper	\N	21fe74ec-f2b2-4db8-a265-f93d5c13799a
89c80f13-f7a8-403b-a7a3-55ae44944630	audience resolve	openid-connect	oidc-audience-resolve-mapper	\N	21fe74ec-f2b2-4db8-a265-f93d5c13799a
4ba99612-e88f-442c-a60b-c48d638eb59c	allowed web origins	openid-connect	oidc-allowed-origins-mapper	\N	534ca9a6-a03a-4d7a-8a98-dcc38ef21037
22cc362c-a938-48a3-bd56-dc1e33a43320	upn	openid-connect	oidc-usermodel-attribute-mapper	\N	bba6e605-d173-474e-acda-e11466edb849
15427c84-eed1-42ae-ab9a-384cdfcc8af2	groups	openid-connect	oidc-usermodel-realm-role-mapper	\N	bba6e605-d173-474e-acda-e11466edb849
27352729-94be-4113-9332-33279ba1ad34	acr loa level	openid-connect	oidc-acr-mapper	\N	00a1f346-1fec-49df-babc-d4e8bd08f153
fae58684-370d-4dd3-9d14-4071e5c60d86	auth_time	openid-connect	oidc-usersessionmodel-note-mapper	\N	05daeb35-99d4-4e2b-a950-58d5d6216c6d
a1a37115-7e19-4882-ba01-eee87bcbcf93	sub	openid-connect	oidc-sub-mapper	\N	05daeb35-99d4-4e2b-a950-58d5d6216c6d
7e62b81c-7dee-42e2-a7b6-d92b49d6fdc1	Client ID	openid-connect	oidc-usersessionmodel-note-mapper	\N	cdaee50b-08de-40d2-ba60-da6d1f693ea6
bae61734-652d-40bc-8774-7c2c5f47a5d0	Client Host	openid-connect	oidc-usersessionmodel-note-mapper	\N	cdaee50b-08de-40d2-ba60-da6d1f693ea6
4cfd3546-4c0d-41ac-909a-f349ea9d39d5	Client IP Address	openid-connect	oidc-usersessionmodel-note-mapper	\N	cdaee50b-08de-40d2-ba60-da6d1f693ea6
8437f4fc-6552-4f81-9e5f-74c5e56520a6	organization	openid-connect	oidc-organization-membership-mapper	\N	29d30eff-1b4e-4329-b636-3d7362d07bb9
2557c650-36c5-4a82-b7ee-50ca605eb50f	audience resolve	openid-connect	oidc-audience-resolve-mapper	cb62a428-ef52-427a-9325-a6c36eb4a101	\N
9fb60b83-0efe-45ab-ba30-9a94c6ddd402	role list	saml	saml-role-list-mapper	\N	0f037268-a24f-4da2-ae35-4a840f3fa4b0
0b9b474b-4e46-4813-9100-b1e2589cb878	organization	saml	saml-organization-membership-mapper	\N	285fa1c7-9e6a-4a45-9ba6-ca1817ed2b8d
b35ac491-9f79-46bf-b945-500390155717	full name	openid-connect	oidc-full-name-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
855a4283-b18b-4c90-a6fa-2dca777c433f	family name	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
7a1bb27d-6351-45f3-85f0-8827e62e300f	given name	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
a354b6c3-9b50-488b-8bf2-6183df140f7a	middle name	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
89e85f80-ba24-4239-81d4-af11e70407e4	nickname	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
e285a748-2262-4c66-b78f-55ae44a607b9	username	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
08276edf-6db3-4e64-83b2-e51a559da69a	profile	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
073b4584-5a48-45fc-a958-4546c0643c5c	picture	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
9160d678-d823-46e4-a885-8c283e83a185	website	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
e4927672-9b6f-4b80-8476-663510195bfd	gender	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
8f34e398-e8fd-49fa-9789-8e3fcf333219	birthdate	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
dcf155ee-c150-4f60-9bc8-d1914db377dc	zoneinfo	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
d80f16f6-5d22-46ac-8b45-1bb5934c92c2	locale	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
b55da2d3-c512-4027-b9ca-5a0763804053	updated at	openid-connect	oidc-usermodel-attribute-mapper	\N	90548b2e-b1e2-4395-88d9-d528657112cb
92cbfa6a-512d-47cd-8421-fb05355752b0	email	openid-connect	oidc-usermodel-attribute-mapper	\N	a8843709-650d-4c4a-8193-c35b6b8c47c1
733b8b92-d3e8-4fa5-9ff8-ffbdef30feb0	email verified	openid-connect	oidc-usermodel-property-mapper	\N	a8843709-650d-4c4a-8193-c35b6b8c47c1
202bd1f7-dfb4-49b3-a863-2d18e57a1595	address	openid-connect	oidc-address-mapper	\N	e4058d2c-2223-4005-b35e-437bf0a30bf3
2cec6016-1527-4f2b-8748-9a2d0f017893	phone number	openid-connect	oidc-usermodel-attribute-mapper	\N	665919e0-e18b-4807-a013-ace17d283230
3582f119-fa5d-46b8-8708-6936232b5183	phone number verified	openid-connect	oidc-usermodel-attribute-mapper	\N	665919e0-e18b-4807-a013-ace17d283230
635bed38-cf4a-4bbf-84df-b2c5029d5f44	realm roles	openid-connect	oidc-usermodel-realm-role-mapper	\N	75af72de-20c4-47c3-be8d-9042267b8d84
586e4756-0559-454d-a422-05dbdfe2df20	client roles	openid-connect	oidc-usermodel-client-role-mapper	\N	75af72de-20c4-47c3-be8d-9042267b8d84
637243f7-fa28-4639-8659-49b0ee4f3b3c	audience resolve	openid-connect	oidc-audience-resolve-mapper	\N	75af72de-20c4-47c3-be8d-9042267b8d84
e4e2173d-97c8-4739-a560-7d7059888dae	allowed web origins	openid-connect	oidc-allowed-origins-mapper	\N	59c52a83-00cf-4405-a300-d92b1c1fbf7d
0223d134-690a-47b0-b84a-baa1eb88a7ca	upn	openid-connect	oidc-usermodel-attribute-mapper	\N	9c443629-40d6-4507-abe9-0d0712226f01
abe48e97-d65b-4301-979f-b3b3afc5462f	groups	openid-connect	oidc-usermodel-realm-role-mapper	\N	9c443629-40d6-4507-abe9-0d0712226f01
ae3e29b3-abf1-4436-af3e-fa5563d49f9b	acr loa level	openid-connect	oidc-acr-mapper	\N	b91469fc-6d25-428c-a1dd-265c66ff4381
411ee71c-1929-4dbf-9a6f-a478cacc0506	auth_time	openid-connect	oidc-usersessionmodel-note-mapper	\N	ff3b61c3-a6f5-4045-978d-a5329c7a3116
10e31612-f297-42b9-8150-ac0e00419099	sub	openid-connect	oidc-sub-mapper	\N	ff3b61c3-a6f5-4045-978d-a5329c7a3116
ac1908aa-5f8d-48c4-bed7-b94396f73530	Client ID	openid-connect	oidc-usersessionmodel-note-mapper	\N	b750d1b2-5326-4647-89fa-7719de38bede
43058d71-ac74-4456-90cb-f8d1fe915ab9	Client Host	openid-connect	oidc-usersessionmodel-note-mapper	\N	b750d1b2-5326-4647-89fa-7719de38bede
3b7a695d-57ff-4e3d-9d67-b1005288cffa	Client IP Address	openid-connect	oidc-usersessionmodel-note-mapper	\N	b750d1b2-5326-4647-89fa-7719de38bede
8f09d69e-ab95-4c61-9970-610555eb0d17	organization	openid-connect	oidc-organization-membership-mapper	\N	1600f974-e913-47a4-9ee4-8cde37ef4063
1e807d1e-40f5-4ab3-880f-ac0f8397216c	locale	openid-connect	oidc-usermodel-attribute-mapper	dfff55ee-f6dd-41a1-ad67-62249befee37	\N
3d9c87cb-9cc1-45e5-9f20-7786b9187df5	groups	openid-connect	oidc-group-membership-mapper	deedc2bb-7bc2-4488-bf77-0f51a7bceddb	\N
f171e97c-bfdc-4be8-b8e7-37917567471e	groups	openid-connect	oidc-group-membership-mapper	6793fcc4-2de6-4a58-962e-37fff70550af	\N
\.


ALTER TABLE public.protocol_mapper ENABLE TRIGGER ALL;

--
-- Data for Name: protocol_mapper_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.protocol_mapper_config DISABLE TRIGGER ALL;

COPY public.protocol_mapper_config (protocol_mapper_id, value, name) FROM stdin;
b61d4ba2-1663-4361-a128-80c6e6538c46	true	introspection.token.claim
b61d4ba2-1663-4361-a128-80c6e6538c46	true	userinfo.token.claim
b61d4ba2-1663-4361-a128-80c6e6538c46	locale	user.attribute
b61d4ba2-1663-4361-a128-80c6e6538c46	true	id.token.claim
b61d4ba2-1663-4361-a128-80c6e6538c46	true	access.token.claim
b61d4ba2-1663-4361-a128-80c6e6538c46	locale	claim.name
b61d4ba2-1663-4361-a128-80c6e6538c46	String	jsonType.label
7870f20e-351d-4b25-bfae-b970ba8fcd18	false	single
7870f20e-351d-4b25-bfae-b970ba8fcd18	Basic	attribute.nameformat
7870f20e-351d-4b25-bfae-b970ba8fcd18	Role	attribute.name
046fff3b-1023-4b85-8c1c-47a7c757ffce	true	introspection.token.claim
046fff3b-1023-4b85-8c1c-47a7c757ffce	true	userinfo.token.claim
046fff3b-1023-4b85-8c1c-47a7c757ffce	zoneinfo	user.attribute
046fff3b-1023-4b85-8c1c-47a7c757ffce	true	id.token.claim
046fff3b-1023-4b85-8c1c-47a7c757ffce	true	access.token.claim
046fff3b-1023-4b85-8c1c-47a7c757ffce	zoneinfo	claim.name
046fff3b-1023-4b85-8c1c-47a7c757ffce	String	jsonType.label
0916738a-72a7-4ba4-843a-916adaf03c8a	true	introspection.token.claim
0916738a-72a7-4ba4-843a-916adaf03c8a	true	userinfo.token.claim
0916738a-72a7-4ba4-843a-916adaf03c8a	nickname	user.attribute
0916738a-72a7-4ba4-843a-916adaf03c8a	true	id.token.claim
0916738a-72a7-4ba4-843a-916adaf03c8a	true	access.token.claim
0916738a-72a7-4ba4-843a-916adaf03c8a	nickname	claim.name
0916738a-72a7-4ba4-843a-916adaf03c8a	String	jsonType.label
1c3edea1-2fe9-4c2e-b8ea-2cee84b0d598	true	introspection.token.claim
1c3edea1-2fe9-4c2e-b8ea-2cee84b0d598	true	userinfo.token.claim
1c3edea1-2fe9-4c2e-b8ea-2cee84b0d598	birthdate	user.attribute
1c3edea1-2fe9-4c2e-b8ea-2cee84b0d598	true	id.token.claim
1c3edea1-2fe9-4c2e-b8ea-2cee84b0d598	true	access.token.claim
1c3edea1-2fe9-4c2e-b8ea-2cee84b0d598	birthdate	claim.name
1c3edea1-2fe9-4c2e-b8ea-2cee84b0d598	String	jsonType.label
23bc6650-db97-447a-863e-cc6ee9c5c794	true	introspection.token.claim
23bc6650-db97-447a-863e-cc6ee9c5c794	true	userinfo.token.claim
23bc6650-db97-447a-863e-cc6ee9c5c794	lastName	user.attribute
23bc6650-db97-447a-863e-cc6ee9c5c794	true	id.token.claim
23bc6650-db97-447a-863e-cc6ee9c5c794	true	access.token.claim
23bc6650-db97-447a-863e-cc6ee9c5c794	family_name	claim.name
23bc6650-db97-447a-863e-cc6ee9c5c794	String	jsonType.label
26104c86-2adf-479b-9e71-113d770cc4bb	true	introspection.token.claim
26104c86-2adf-479b-9e71-113d770cc4bb	true	userinfo.token.claim
26104c86-2adf-479b-9e71-113d770cc4bb	gender	user.attribute
26104c86-2adf-479b-9e71-113d770cc4bb	true	id.token.claim
26104c86-2adf-479b-9e71-113d770cc4bb	true	access.token.claim
26104c86-2adf-479b-9e71-113d770cc4bb	gender	claim.name
26104c86-2adf-479b-9e71-113d770cc4bb	String	jsonType.label
48d90ac0-653b-4a95-8213-0331108423eb	true	introspection.token.claim
48d90ac0-653b-4a95-8213-0331108423eb	true	userinfo.token.claim
48d90ac0-653b-4a95-8213-0331108423eb	true	id.token.claim
48d90ac0-653b-4a95-8213-0331108423eb	true	access.token.claim
5219767d-05d9-4038-a4f0-ba324bf57671	true	introspection.token.claim
5219767d-05d9-4038-a4f0-ba324bf57671	true	userinfo.token.claim
5219767d-05d9-4038-a4f0-ba324bf57671	profile	user.attribute
5219767d-05d9-4038-a4f0-ba324bf57671	true	id.token.claim
5219767d-05d9-4038-a4f0-ba324bf57671	true	access.token.claim
5219767d-05d9-4038-a4f0-ba324bf57671	profile	claim.name
5219767d-05d9-4038-a4f0-ba324bf57671	String	jsonType.label
5e0d63d2-c3bc-4b03-b729-78f22359b47d	true	introspection.token.claim
5e0d63d2-c3bc-4b03-b729-78f22359b47d	true	userinfo.token.claim
5e0d63d2-c3bc-4b03-b729-78f22359b47d	username	user.attribute
5e0d63d2-c3bc-4b03-b729-78f22359b47d	true	id.token.claim
5e0d63d2-c3bc-4b03-b729-78f22359b47d	true	access.token.claim
5e0d63d2-c3bc-4b03-b729-78f22359b47d	preferred_username	claim.name
5e0d63d2-c3bc-4b03-b729-78f22359b47d	String	jsonType.label
659bcc5e-e760-4dad-9f0c-de272ec06322	true	introspection.token.claim
659bcc5e-e760-4dad-9f0c-de272ec06322	true	userinfo.token.claim
659bcc5e-e760-4dad-9f0c-de272ec06322	website	user.attribute
659bcc5e-e760-4dad-9f0c-de272ec06322	true	id.token.claim
659bcc5e-e760-4dad-9f0c-de272ec06322	true	access.token.claim
659bcc5e-e760-4dad-9f0c-de272ec06322	website	claim.name
659bcc5e-e760-4dad-9f0c-de272ec06322	String	jsonType.label
69d39419-8e56-4030-b8f3-c362f6461ba8	true	introspection.token.claim
69d39419-8e56-4030-b8f3-c362f6461ba8	true	userinfo.token.claim
69d39419-8e56-4030-b8f3-c362f6461ba8	updatedAt	user.attribute
69d39419-8e56-4030-b8f3-c362f6461ba8	true	id.token.claim
69d39419-8e56-4030-b8f3-c362f6461ba8	true	access.token.claim
69d39419-8e56-4030-b8f3-c362f6461ba8	updated_at	claim.name
69d39419-8e56-4030-b8f3-c362f6461ba8	long	jsonType.label
a0b777e5-7a3e-4550-8dc0-47920b297804	true	introspection.token.claim
a0b777e5-7a3e-4550-8dc0-47920b297804	true	userinfo.token.claim
a0b777e5-7a3e-4550-8dc0-47920b297804	locale	user.attribute
a0b777e5-7a3e-4550-8dc0-47920b297804	true	id.token.claim
a0b777e5-7a3e-4550-8dc0-47920b297804	true	access.token.claim
a0b777e5-7a3e-4550-8dc0-47920b297804	locale	claim.name
a0b777e5-7a3e-4550-8dc0-47920b297804	String	jsonType.label
dccc6375-5073-40e7-aa04-4ff8b5e17a3f	true	introspection.token.claim
dccc6375-5073-40e7-aa04-4ff8b5e17a3f	true	userinfo.token.claim
dccc6375-5073-40e7-aa04-4ff8b5e17a3f	middleName	user.attribute
dccc6375-5073-40e7-aa04-4ff8b5e17a3f	true	id.token.claim
dccc6375-5073-40e7-aa04-4ff8b5e17a3f	true	access.token.claim
dccc6375-5073-40e7-aa04-4ff8b5e17a3f	middle_name	claim.name
dccc6375-5073-40e7-aa04-4ff8b5e17a3f	String	jsonType.label
e86fdb8f-83cb-49d9-9f22-e3dc775098f9	true	introspection.token.claim
e86fdb8f-83cb-49d9-9f22-e3dc775098f9	true	userinfo.token.claim
e86fdb8f-83cb-49d9-9f22-e3dc775098f9	picture	user.attribute
e86fdb8f-83cb-49d9-9f22-e3dc775098f9	true	id.token.claim
e86fdb8f-83cb-49d9-9f22-e3dc775098f9	true	access.token.claim
e86fdb8f-83cb-49d9-9f22-e3dc775098f9	picture	claim.name
e86fdb8f-83cb-49d9-9f22-e3dc775098f9	String	jsonType.label
f91a2578-2877-46c1-8337-682110a041af	true	introspection.token.claim
f91a2578-2877-46c1-8337-682110a041af	true	userinfo.token.claim
f91a2578-2877-46c1-8337-682110a041af	firstName	user.attribute
f91a2578-2877-46c1-8337-682110a041af	true	id.token.claim
f91a2578-2877-46c1-8337-682110a041af	true	access.token.claim
f91a2578-2877-46c1-8337-682110a041af	given_name	claim.name
f91a2578-2877-46c1-8337-682110a041af	String	jsonType.label
177a2006-f164-414c-a61e-146cbd83562a	true	introspection.token.claim
177a2006-f164-414c-a61e-146cbd83562a	true	userinfo.token.claim
177a2006-f164-414c-a61e-146cbd83562a	email	user.attribute
177a2006-f164-414c-a61e-146cbd83562a	true	id.token.claim
177a2006-f164-414c-a61e-146cbd83562a	true	access.token.claim
177a2006-f164-414c-a61e-146cbd83562a	email	claim.name
177a2006-f164-414c-a61e-146cbd83562a	String	jsonType.label
391425ec-6d53-4e30-98a4-910f404fe349	true	introspection.token.claim
391425ec-6d53-4e30-98a4-910f404fe349	true	userinfo.token.claim
391425ec-6d53-4e30-98a4-910f404fe349	emailVerified	user.attribute
391425ec-6d53-4e30-98a4-910f404fe349	true	id.token.claim
391425ec-6d53-4e30-98a4-910f404fe349	true	access.token.claim
391425ec-6d53-4e30-98a4-910f404fe349	email_verified	claim.name
391425ec-6d53-4e30-98a4-910f404fe349	boolean	jsonType.label
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	formatted	user.attribute.formatted
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	country	user.attribute.country
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	true	introspection.token.claim
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	postal_code	user.attribute.postal_code
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	true	userinfo.token.claim
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	street	user.attribute.street
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	true	id.token.claim
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	region	user.attribute.region
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	true	access.token.claim
9e8010d9-e517-4fba-bc3a-cc767d0a91a9	locality	user.attribute.locality
18108b53-a5b1-4a89-b9fc-04b2780802d5	true	introspection.token.claim
18108b53-a5b1-4a89-b9fc-04b2780802d5	true	userinfo.token.claim
18108b53-a5b1-4a89-b9fc-04b2780802d5	phoneNumber	user.attribute
18108b53-a5b1-4a89-b9fc-04b2780802d5	true	id.token.claim
18108b53-a5b1-4a89-b9fc-04b2780802d5	true	access.token.claim
18108b53-a5b1-4a89-b9fc-04b2780802d5	phone_number	claim.name
18108b53-a5b1-4a89-b9fc-04b2780802d5	String	jsonType.label
90a4a114-5684-407c-87ea-1aed9095230e	true	introspection.token.claim
90a4a114-5684-407c-87ea-1aed9095230e	true	userinfo.token.claim
90a4a114-5684-407c-87ea-1aed9095230e	phoneNumberVerified	user.attribute
90a4a114-5684-407c-87ea-1aed9095230e	true	id.token.claim
90a4a114-5684-407c-87ea-1aed9095230e	true	access.token.claim
90a4a114-5684-407c-87ea-1aed9095230e	phone_number_verified	claim.name
90a4a114-5684-407c-87ea-1aed9095230e	boolean	jsonType.label
63e32133-cf94-4f8b-8b4b-a9ed5cb2ac17	true	introspection.token.claim
63e32133-cf94-4f8b-8b4b-a9ed5cb2ac17	true	multivalued
63e32133-cf94-4f8b-8b4b-a9ed5cb2ac17	foo	user.attribute
63e32133-cf94-4f8b-8b4b-a9ed5cb2ac17	true	access.token.claim
63e32133-cf94-4f8b-8b4b-a9ed5cb2ac17	resource_access.${client_id}.roles	claim.name
63e32133-cf94-4f8b-8b4b-a9ed5cb2ac17	String	jsonType.label
89c80f13-f7a8-403b-a7a3-55ae44944630	true	introspection.token.claim
89c80f13-f7a8-403b-a7a3-55ae44944630	true	access.token.claim
a58ab5f0-3d53-4305-8ba6-4b310a9b9de1	true	introspection.token.claim
a58ab5f0-3d53-4305-8ba6-4b310a9b9de1	true	multivalued
a58ab5f0-3d53-4305-8ba6-4b310a9b9de1	foo	user.attribute
a58ab5f0-3d53-4305-8ba6-4b310a9b9de1	true	access.token.claim
a58ab5f0-3d53-4305-8ba6-4b310a9b9de1	realm_access.roles	claim.name
a58ab5f0-3d53-4305-8ba6-4b310a9b9de1	String	jsonType.label
4ba99612-e88f-442c-a60b-c48d638eb59c	true	introspection.token.claim
4ba99612-e88f-442c-a60b-c48d638eb59c	true	access.token.claim
15427c84-eed1-42ae-ab9a-384cdfcc8af2	true	introspection.token.claim
15427c84-eed1-42ae-ab9a-384cdfcc8af2	true	multivalued
15427c84-eed1-42ae-ab9a-384cdfcc8af2	foo	user.attribute
15427c84-eed1-42ae-ab9a-384cdfcc8af2	true	id.token.claim
15427c84-eed1-42ae-ab9a-384cdfcc8af2	true	access.token.claim
15427c84-eed1-42ae-ab9a-384cdfcc8af2	groups	claim.name
15427c84-eed1-42ae-ab9a-384cdfcc8af2	String	jsonType.label
22cc362c-a938-48a3-bd56-dc1e33a43320	true	introspection.token.claim
22cc362c-a938-48a3-bd56-dc1e33a43320	true	userinfo.token.claim
22cc362c-a938-48a3-bd56-dc1e33a43320	username	user.attribute
22cc362c-a938-48a3-bd56-dc1e33a43320	true	id.token.claim
22cc362c-a938-48a3-bd56-dc1e33a43320	true	access.token.claim
22cc362c-a938-48a3-bd56-dc1e33a43320	upn	claim.name
22cc362c-a938-48a3-bd56-dc1e33a43320	String	jsonType.label
27352729-94be-4113-9332-33279ba1ad34	true	introspection.token.claim
27352729-94be-4113-9332-33279ba1ad34	true	id.token.claim
27352729-94be-4113-9332-33279ba1ad34	true	access.token.claim
a1a37115-7e19-4882-ba01-eee87bcbcf93	true	introspection.token.claim
a1a37115-7e19-4882-ba01-eee87bcbcf93	true	access.token.claim
fae58684-370d-4dd3-9d14-4071e5c60d86	AUTH_TIME	user.session.note
fae58684-370d-4dd3-9d14-4071e5c60d86	true	introspection.token.claim
fae58684-370d-4dd3-9d14-4071e5c60d86	true	id.token.claim
fae58684-370d-4dd3-9d14-4071e5c60d86	true	access.token.claim
fae58684-370d-4dd3-9d14-4071e5c60d86	auth_time	claim.name
fae58684-370d-4dd3-9d14-4071e5c60d86	long	jsonType.label
4cfd3546-4c0d-41ac-909a-f349ea9d39d5	clientAddress	user.session.note
4cfd3546-4c0d-41ac-909a-f349ea9d39d5	true	introspection.token.claim
4cfd3546-4c0d-41ac-909a-f349ea9d39d5	true	id.token.claim
4cfd3546-4c0d-41ac-909a-f349ea9d39d5	true	access.token.claim
4cfd3546-4c0d-41ac-909a-f349ea9d39d5	clientAddress	claim.name
4cfd3546-4c0d-41ac-909a-f349ea9d39d5	String	jsonType.label
7e62b81c-7dee-42e2-a7b6-d92b49d6fdc1	client_id	user.session.note
7e62b81c-7dee-42e2-a7b6-d92b49d6fdc1	true	introspection.token.claim
7e62b81c-7dee-42e2-a7b6-d92b49d6fdc1	true	id.token.claim
7e62b81c-7dee-42e2-a7b6-d92b49d6fdc1	true	access.token.claim
7e62b81c-7dee-42e2-a7b6-d92b49d6fdc1	client_id	claim.name
7e62b81c-7dee-42e2-a7b6-d92b49d6fdc1	String	jsonType.label
bae61734-652d-40bc-8774-7c2c5f47a5d0	clientHost	user.session.note
bae61734-652d-40bc-8774-7c2c5f47a5d0	true	introspection.token.claim
bae61734-652d-40bc-8774-7c2c5f47a5d0	true	id.token.claim
bae61734-652d-40bc-8774-7c2c5f47a5d0	true	access.token.claim
bae61734-652d-40bc-8774-7c2c5f47a5d0	clientHost	claim.name
bae61734-652d-40bc-8774-7c2c5f47a5d0	String	jsonType.label
8437f4fc-6552-4f81-9e5f-74c5e56520a6	true	introspection.token.claim
8437f4fc-6552-4f81-9e5f-74c5e56520a6	true	multivalued
8437f4fc-6552-4f81-9e5f-74c5e56520a6	true	id.token.claim
8437f4fc-6552-4f81-9e5f-74c5e56520a6	true	access.token.claim
8437f4fc-6552-4f81-9e5f-74c5e56520a6	organization	claim.name
8437f4fc-6552-4f81-9e5f-74c5e56520a6	String	jsonType.label
9fb60b83-0efe-45ab-ba30-9a94c6ddd402	false	single
9fb60b83-0efe-45ab-ba30-9a94c6ddd402	Basic	attribute.nameformat
9fb60b83-0efe-45ab-ba30-9a94c6ddd402	Role	attribute.name
073b4584-5a48-45fc-a958-4546c0643c5c	true	introspection.token.claim
073b4584-5a48-45fc-a958-4546c0643c5c	true	userinfo.token.claim
073b4584-5a48-45fc-a958-4546c0643c5c	picture	user.attribute
073b4584-5a48-45fc-a958-4546c0643c5c	true	id.token.claim
073b4584-5a48-45fc-a958-4546c0643c5c	true	access.token.claim
073b4584-5a48-45fc-a958-4546c0643c5c	picture	claim.name
073b4584-5a48-45fc-a958-4546c0643c5c	String	jsonType.label
08276edf-6db3-4e64-83b2-e51a559da69a	true	introspection.token.claim
08276edf-6db3-4e64-83b2-e51a559da69a	true	userinfo.token.claim
08276edf-6db3-4e64-83b2-e51a559da69a	profile	user.attribute
08276edf-6db3-4e64-83b2-e51a559da69a	true	id.token.claim
08276edf-6db3-4e64-83b2-e51a559da69a	true	access.token.claim
08276edf-6db3-4e64-83b2-e51a559da69a	profile	claim.name
08276edf-6db3-4e64-83b2-e51a559da69a	String	jsonType.label
7a1bb27d-6351-45f3-85f0-8827e62e300f	true	introspection.token.claim
7a1bb27d-6351-45f3-85f0-8827e62e300f	true	userinfo.token.claim
7a1bb27d-6351-45f3-85f0-8827e62e300f	firstName	user.attribute
7a1bb27d-6351-45f3-85f0-8827e62e300f	true	id.token.claim
7a1bb27d-6351-45f3-85f0-8827e62e300f	true	access.token.claim
7a1bb27d-6351-45f3-85f0-8827e62e300f	given_name	claim.name
7a1bb27d-6351-45f3-85f0-8827e62e300f	String	jsonType.label
855a4283-b18b-4c90-a6fa-2dca777c433f	true	introspection.token.claim
855a4283-b18b-4c90-a6fa-2dca777c433f	true	userinfo.token.claim
855a4283-b18b-4c90-a6fa-2dca777c433f	lastName	user.attribute
855a4283-b18b-4c90-a6fa-2dca777c433f	true	id.token.claim
855a4283-b18b-4c90-a6fa-2dca777c433f	true	access.token.claim
855a4283-b18b-4c90-a6fa-2dca777c433f	family_name	claim.name
855a4283-b18b-4c90-a6fa-2dca777c433f	String	jsonType.label
89e85f80-ba24-4239-81d4-af11e70407e4	true	introspection.token.claim
89e85f80-ba24-4239-81d4-af11e70407e4	true	userinfo.token.claim
89e85f80-ba24-4239-81d4-af11e70407e4	nickname	user.attribute
89e85f80-ba24-4239-81d4-af11e70407e4	true	id.token.claim
89e85f80-ba24-4239-81d4-af11e70407e4	true	access.token.claim
89e85f80-ba24-4239-81d4-af11e70407e4	nickname	claim.name
89e85f80-ba24-4239-81d4-af11e70407e4	String	jsonType.label
8f34e398-e8fd-49fa-9789-8e3fcf333219	true	introspection.token.claim
8f34e398-e8fd-49fa-9789-8e3fcf333219	true	userinfo.token.claim
8f34e398-e8fd-49fa-9789-8e3fcf333219	birthdate	user.attribute
8f34e398-e8fd-49fa-9789-8e3fcf333219	true	id.token.claim
8f34e398-e8fd-49fa-9789-8e3fcf333219	true	access.token.claim
8f34e398-e8fd-49fa-9789-8e3fcf333219	birthdate	claim.name
8f34e398-e8fd-49fa-9789-8e3fcf333219	String	jsonType.label
9160d678-d823-46e4-a885-8c283e83a185	true	introspection.token.claim
9160d678-d823-46e4-a885-8c283e83a185	true	userinfo.token.claim
9160d678-d823-46e4-a885-8c283e83a185	website	user.attribute
9160d678-d823-46e4-a885-8c283e83a185	true	id.token.claim
9160d678-d823-46e4-a885-8c283e83a185	true	access.token.claim
9160d678-d823-46e4-a885-8c283e83a185	website	claim.name
9160d678-d823-46e4-a885-8c283e83a185	String	jsonType.label
a354b6c3-9b50-488b-8bf2-6183df140f7a	true	introspection.token.claim
a354b6c3-9b50-488b-8bf2-6183df140f7a	true	userinfo.token.claim
a354b6c3-9b50-488b-8bf2-6183df140f7a	middleName	user.attribute
a354b6c3-9b50-488b-8bf2-6183df140f7a	true	id.token.claim
a354b6c3-9b50-488b-8bf2-6183df140f7a	true	access.token.claim
a354b6c3-9b50-488b-8bf2-6183df140f7a	middle_name	claim.name
a354b6c3-9b50-488b-8bf2-6183df140f7a	String	jsonType.label
b35ac491-9f79-46bf-b945-500390155717	true	introspection.token.claim
b35ac491-9f79-46bf-b945-500390155717	true	userinfo.token.claim
b35ac491-9f79-46bf-b945-500390155717	true	id.token.claim
b35ac491-9f79-46bf-b945-500390155717	true	access.token.claim
b55da2d3-c512-4027-b9ca-5a0763804053	true	introspection.token.claim
b55da2d3-c512-4027-b9ca-5a0763804053	true	userinfo.token.claim
b55da2d3-c512-4027-b9ca-5a0763804053	updatedAt	user.attribute
b55da2d3-c512-4027-b9ca-5a0763804053	true	id.token.claim
b55da2d3-c512-4027-b9ca-5a0763804053	true	access.token.claim
b55da2d3-c512-4027-b9ca-5a0763804053	updated_at	claim.name
b55da2d3-c512-4027-b9ca-5a0763804053	long	jsonType.label
d80f16f6-5d22-46ac-8b45-1bb5934c92c2	true	introspection.token.claim
d80f16f6-5d22-46ac-8b45-1bb5934c92c2	true	userinfo.token.claim
d80f16f6-5d22-46ac-8b45-1bb5934c92c2	locale	user.attribute
d80f16f6-5d22-46ac-8b45-1bb5934c92c2	true	id.token.claim
d80f16f6-5d22-46ac-8b45-1bb5934c92c2	true	access.token.claim
d80f16f6-5d22-46ac-8b45-1bb5934c92c2	locale	claim.name
d80f16f6-5d22-46ac-8b45-1bb5934c92c2	String	jsonType.label
dcf155ee-c150-4f60-9bc8-d1914db377dc	true	introspection.token.claim
dcf155ee-c150-4f60-9bc8-d1914db377dc	true	userinfo.token.claim
dcf155ee-c150-4f60-9bc8-d1914db377dc	zoneinfo	user.attribute
dcf155ee-c150-4f60-9bc8-d1914db377dc	true	id.token.claim
dcf155ee-c150-4f60-9bc8-d1914db377dc	true	access.token.claim
dcf155ee-c150-4f60-9bc8-d1914db377dc	zoneinfo	claim.name
dcf155ee-c150-4f60-9bc8-d1914db377dc	String	jsonType.label
e285a748-2262-4c66-b78f-55ae44a607b9	true	introspection.token.claim
e285a748-2262-4c66-b78f-55ae44a607b9	true	userinfo.token.claim
e285a748-2262-4c66-b78f-55ae44a607b9	username	user.attribute
e285a748-2262-4c66-b78f-55ae44a607b9	true	id.token.claim
e285a748-2262-4c66-b78f-55ae44a607b9	true	access.token.claim
e285a748-2262-4c66-b78f-55ae44a607b9	preferred_username	claim.name
e285a748-2262-4c66-b78f-55ae44a607b9	String	jsonType.label
e4927672-9b6f-4b80-8476-663510195bfd	true	introspection.token.claim
e4927672-9b6f-4b80-8476-663510195bfd	true	userinfo.token.claim
e4927672-9b6f-4b80-8476-663510195bfd	gender	user.attribute
e4927672-9b6f-4b80-8476-663510195bfd	true	id.token.claim
e4927672-9b6f-4b80-8476-663510195bfd	true	access.token.claim
e4927672-9b6f-4b80-8476-663510195bfd	gender	claim.name
e4927672-9b6f-4b80-8476-663510195bfd	String	jsonType.label
733b8b92-d3e8-4fa5-9ff8-ffbdef30feb0	true	introspection.token.claim
733b8b92-d3e8-4fa5-9ff8-ffbdef30feb0	true	userinfo.token.claim
733b8b92-d3e8-4fa5-9ff8-ffbdef30feb0	emailVerified	user.attribute
733b8b92-d3e8-4fa5-9ff8-ffbdef30feb0	true	id.token.claim
733b8b92-d3e8-4fa5-9ff8-ffbdef30feb0	true	access.token.claim
733b8b92-d3e8-4fa5-9ff8-ffbdef30feb0	email_verified	claim.name
733b8b92-d3e8-4fa5-9ff8-ffbdef30feb0	boolean	jsonType.label
92cbfa6a-512d-47cd-8421-fb05355752b0	true	introspection.token.claim
92cbfa6a-512d-47cd-8421-fb05355752b0	true	userinfo.token.claim
92cbfa6a-512d-47cd-8421-fb05355752b0	email	user.attribute
92cbfa6a-512d-47cd-8421-fb05355752b0	true	id.token.claim
92cbfa6a-512d-47cd-8421-fb05355752b0	true	access.token.claim
92cbfa6a-512d-47cd-8421-fb05355752b0	email	claim.name
92cbfa6a-512d-47cd-8421-fb05355752b0	String	jsonType.label
202bd1f7-dfb4-49b3-a863-2d18e57a1595	formatted	user.attribute.formatted
202bd1f7-dfb4-49b3-a863-2d18e57a1595	country	user.attribute.country
202bd1f7-dfb4-49b3-a863-2d18e57a1595	true	introspection.token.claim
202bd1f7-dfb4-49b3-a863-2d18e57a1595	postal_code	user.attribute.postal_code
202bd1f7-dfb4-49b3-a863-2d18e57a1595	true	userinfo.token.claim
202bd1f7-dfb4-49b3-a863-2d18e57a1595	street	user.attribute.street
202bd1f7-dfb4-49b3-a863-2d18e57a1595	true	id.token.claim
202bd1f7-dfb4-49b3-a863-2d18e57a1595	region	user.attribute.region
202bd1f7-dfb4-49b3-a863-2d18e57a1595	true	access.token.claim
202bd1f7-dfb4-49b3-a863-2d18e57a1595	locality	user.attribute.locality
2cec6016-1527-4f2b-8748-9a2d0f017893	true	introspection.token.claim
2cec6016-1527-4f2b-8748-9a2d0f017893	true	userinfo.token.claim
2cec6016-1527-4f2b-8748-9a2d0f017893	phoneNumber	user.attribute
2cec6016-1527-4f2b-8748-9a2d0f017893	true	id.token.claim
2cec6016-1527-4f2b-8748-9a2d0f017893	true	access.token.claim
2cec6016-1527-4f2b-8748-9a2d0f017893	phone_number	claim.name
2cec6016-1527-4f2b-8748-9a2d0f017893	String	jsonType.label
3582f119-fa5d-46b8-8708-6936232b5183	true	introspection.token.claim
3582f119-fa5d-46b8-8708-6936232b5183	true	userinfo.token.claim
3582f119-fa5d-46b8-8708-6936232b5183	phoneNumberVerified	user.attribute
3582f119-fa5d-46b8-8708-6936232b5183	true	id.token.claim
3582f119-fa5d-46b8-8708-6936232b5183	true	access.token.claim
3582f119-fa5d-46b8-8708-6936232b5183	phone_number_verified	claim.name
3582f119-fa5d-46b8-8708-6936232b5183	boolean	jsonType.label
586e4756-0559-454d-a422-05dbdfe2df20	true	introspection.token.claim
586e4756-0559-454d-a422-05dbdfe2df20	true	multivalued
586e4756-0559-454d-a422-05dbdfe2df20	foo	user.attribute
586e4756-0559-454d-a422-05dbdfe2df20	true	access.token.claim
586e4756-0559-454d-a422-05dbdfe2df20	resource_access.${client_id}.roles	claim.name
586e4756-0559-454d-a422-05dbdfe2df20	String	jsonType.label
635bed38-cf4a-4bbf-84df-b2c5029d5f44	true	introspection.token.claim
635bed38-cf4a-4bbf-84df-b2c5029d5f44	true	multivalued
635bed38-cf4a-4bbf-84df-b2c5029d5f44	foo	user.attribute
635bed38-cf4a-4bbf-84df-b2c5029d5f44	true	access.token.claim
635bed38-cf4a-4bbf-84df-b2c5029d5f44	realm_access.roles	claim.name
635bed38-cf4a-4bbf-84df-b2c5029d5f44	String	jsonType.label
637243f7-fa28-4639-8659-49b0ee4f3b3c	true	introspection.token.claim
637243f7-fa28-4639-8659-49b0ee4f3b3c	true	access.token.claim
e4e2173d-97c8-4739-a560-7d7059888dae	true	introspection.token.claim
e4e2173d-97c8-4739-a560-7d7059888dae	true	access.token.claim
0223d134-690a-47b0-b84a-baa1eb88a7ca	true	introspection.token.claim
0223d134-690a-47b0-b84a-baa1eb88a7ca	true	userinfo.token.claim
0223d134-690a-47b0-b84a-baa1eb88a7ca	username	user.attribute
0223d134-690a-47b0-b84a-baa1eb88a7ca	true	id.token.claim
0223d134-690a-47b0-b84a-baa1eb88a7ca	true	access.token.claim
0223d134-690a-47b0-b84a-baa1eb88a7ca	upn	claim.name
0223d134-690a-47b0-b84a-baa1eb88a7ca	String	jsonType.label
abe48e97-d65b-4301-979f-b3b3afc5462f	true	introspection.token.claim
abe48e97-d65b-4301-979f-b3b3afc5462f	true	multivalued
abe48e97-d65b-4301-979f-b3b3afc5462f	foo	user.attribute
abe48e97-d65b-4301-979f-b3b3afc5462f	true	id.token.claim
abe48e97-d65b-4301-979f-b3b3afc5462f	true	access.token.claim
abe48e97-d65b-4301-979f-b3b3afc5462f	groups	claim.name
abe48e97-d65b-4301-979f-b3b3afc5462f	String	jsonType.label
ae3e29b3-abf1-4436-af3e-fa5563d49f9b	true	introspection.token.claim
ae3e29b3-abf1-4436-af3e-fa5563d49f9b	true	id.token.claim
ae3e29b3-abf1-4436-af3e-fa5563d49f9b	true	access.token.claim
10e31612-f297-42b9-8150-ac0e00419099	true	introspection.token.claim
10e31612-f297-42b9-8150-ac0e00419099	true	access.token.claim
411ee71c-1929-4dbf-9a6f-a478cacc0506	AUTH_TIME	user.session.note
411ee71c-1929-4dbf-9a6f-a478cacc0506	true	introspection.token.claim
411ee71c-1929-4dbf-9a6f-a478cacc0506	true	id.token.claim
411ee71c-1929-4dbf-9a6f-a478cacc0506	true	access.token.claim
411ee71c-1929-4dbf-9a6f-a478cacc0506	auth_time	claim.name
411ee71c-1929-4dbf-9a6f-a478cacc0506	long	jsonType.label
3b7a695d-57ff-4e3d-9d67-b1005288cffa	clientAddress	user.session.note
3b7a695d-57ff-4e3d-9d67-b1005288cffa	true	introspection.token.claim
3b7a695d-57ff-4e3d-9d67-b1005288cffa	true	id.token.claim
3b7a695d-57ff-4e3d-9d67-b1005288cffa	true	access.token.claim
3b7a695d-57ff-4e3d-9d67-b1005288cffa	clientAddress	claim.name
3b7a695d-57ff-4e3d-9d67-b1005288cffa	String	jsonType.label
43058d71-ac74-4456-90cb-f8d1fe915ab9	clientHost	user.session.note
43058d71-ac74-4456-90cb-f8d1fe915ab9	true	introspection.token.claim
43058d71-ac74-4456-90cb-f8d1fe915ab9	true	id.token.claim
43058d71-ac74-4456-90cb-f8d1fe915ab9	true	access.token.claim
43058d71-ac74-4456-90cb-f8d1fe915ab9	clientHost	claim.name
43058d71-ac74-4456-90cb-f8d1fe915ab9	String	jsonType.label
ac1908aa-5f8d-48c4-bed7-b94396f73530	client_id	user.session.note
ac1908aa-5f8d-48c4-bed7-b94396f73530	true	introspection.token.claim
ac1908aa-5f8d-48c4-bed7-b94396f73530	true	id.token.claim
ac1908aa-5f8d-48c4-bed7-b94396f73530	true	access.token.claim
ac1908aa-5f8d-48c4-bed7-b94396f73530	client_id	claim.name
ac1908aa-5f8d-48c4-bed7-b94396f73530	String	jsonType.label
8f09d69e-ab95-4c61-9970-610555eb0d17	true	introspection.token.claim
8f09d69e-ab95-4c61-9970-610555eb0d17	true	multivalued
8f09d69e-ab95-4c61-9970-610555eb0d17	true	id.token.claim
8f09d69e-ab95-4c61-9970-610555eb0d17	true	access.token.claim
8f09d69e-ab95-4c61-9970-610555eb0d17	organization	claim.name
8f09d69e-ab95-4c61-9970-610555eb0d17	String	jsonType.label
1e807d1e-40f5-4ab3-880f-ac0f8397216c	true	introspection.token.claim
1e807d1e-40f5-4ab3-880f-ac0f8397216c	true	userinfo.token.claim
1e807d1e-40f5-4ab3-880f-ac0f8397216c	locale	user.attribute
1e807d1e-40f5-4ab3-880f-ac0f8397216c	true	id.token.claim
1e807d1e-40f5-4ab3-880f-ac0f8397216c	true	access.token.claim
1e807d1e-40f5-4ab3-880f-ac0f8397216c	locale	claim.name
1e807d1e-40f5-4ab3-880f-ac0f8397216c	String	jsonType.label
3d9c87cb-9cc1-45e5-9f20-7786b9187df5	true	full.path
3d9c87cb-9cc1-45e5-9f20-7786b9187df5	true	id.token.claim
3d9c87cb-9cc1-45e5-9f20-7786b9187df5	true	access.token.claim
3d9c87cb-9cc1-45e5-9f20-7786b9187df5	groups	claim.name
3d9c87cb-9cc1-45e5-9f20-7786b9187df5	true	userinfo.token.claim
f171e97c-bfdc-4be8-b8e7-37917567471e	true	full.path
f171e97c-bfdc-4be8-b8e7-37917567471e	true	id.token.claim
f171e97c-bfdc-4be8-b8e7-37917567471e	true	access.token.claim
f171e97c-bfdc-4be8-b8e7-37917567471e	groups	claim.name
f171e97c-bfdc-4be8-b8e7-37917567471e	true	userinfo.token.claim
\.


ALTER TABLE public.protocol_mapper_config ENABLE TRIGGER ALL;

--
-- Data for Name: realm_attribute; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.realm_attribute DISABLE TRIGGER ALL;

COPY public.realm_attribute (name, realm_id, value) FROM stdin;
_browser_header.contentSecurityPolicyReportOnly	c98e4221-f981-4c44-9583-8ea686d3acbc	
_browser_header.xContentTypeOptions	c98e4221-f981-4c44-9583-8ea686d3acbc	nosniff
_browser_header.referrerPolicy	c98e4221-f981-4c44-9583-8ea686d3acbc	no-referrer
_browser_header.xRobotsTag	c98e4221-f981-4c44-9583-8ea686d3acbc	none
_browser_header.xFrameOptions	c98e4221-f981-4c44-9583-8ea686d3acbc	SAMEORIGIN
_browser_header.contentSecurityPolicy	c98e4221-f981-4c44-9583-8ea686d3acbc	frame-src 'self'; frame-ancestors 'self'; object-src 'none';
_browser_header.strictTransportSecurity	c98e4221-f981-4c44-9583-8ea686d3acbc	max-age=31536000; includeSubDomains
bruteForceProtected	c98e4221-f981-4c44-9583-8ea686d3acbc	false
permanentLockout	c98e4221-f981-4c44-9583-8ea686d3acbc	false
maxTemporaryLockouts	c98e4221-f981-4c44-9583-8ea686d3acbc	0
bruteForceStrategy	c98e4221-f981-4c44-9583-8ea686d3acbc	MULTIPLE
maxFailureWaitSeconds	c98e4221-f981-4c44-9583-8ea686d3acbc	900
minimumQuickLoginWaitSeconds	c98e4221-f981-4c44-9583-8ea686d3acbc	60
waitIncrementSeconds	c98e4221-f981-4c44-9583-8ea686d3acbc	60
quickLoginCheckMilliSeconds	c98e4221-f981-4c44-9583-8ea686d3acbc	1000
maxDeltaTimeSeconds	c98e4221-f981-4c44-9583-8ea686d3acbc	43200
failureFactor	c98e4221-f981-4c44-9583-8ea686d3acbc	30
realmReusableOtpCode	c98e4221-f981-4c44-9583-8ea686d3acbc	false
firstBrokerLoginFlowId	c98e4221-f981-4c44-9583-8ea686d3acbc	92770d02-ba1e-4767-8885-32a675d81474
displayName	c98e4221-f981-4c44-9583-8ea686d3acbc	Keycloak
displayNameHtml	c98e4221-f981-4c44-9583-8ea686d3acbc	<div class="kc-logo-text"><span>Keycloak</span></div>
defaultSignatureAlgorithm	c98e4221-f981-4c44-9583-8ea686d3acbc	RS256
offlineSessionMaxLifespanEnabled	c98e4221-f981-4c44-9583-8ea686d3acbc	false
offlineSessionMaxLifespan	c98e4221-f981-4c44-9583-8ea686d3acbc	5184000
_browser_header.contentSecurityPolicyReportOnly	blcks	
_browser_header.xContentTypeOptions	blcks	nosniff
_browser_header.referrerPolicy	blcks	no-referrer
_browser_header.xRobotsTag	blcks	none
_browser_header.xFrameOptions	blcks	SAMEORIGIN
_browser_header.contentSecurityPolicy	blcks	frame-src 'self'; frame-ancestors 'self'; object-src 'none';
_browser_header.strictTransportSecurity	blcks	max-age=31536000; includeSubDomains
bruteForceProtected	blcks	false
permanentLockout	blcks	false
maxTemporaryLockouts	blcks	0
bruteForceStrategy	blcks	MULTIPLE
maxFailureWaitSeconds	blcks	900
minimumQuickLoginWaitSeconds	blcks	60
waitIncrementSeconds	blcks	60
quickLoginCheckMilliSeconds	blcks	1000
maxDeltaTimeSeconds	blcks	43200
failureFactor	blcks	30
realmReusableOtpCode	blcks	false
displayName	blcks	Solidblocks
displayNameHtml	blcks	Solidblocks
defaultSignatureAlgorithm	blcks	
offlineSessionMaxLifespanEnabled	blcks	false
offlineSessionMaxLifespan	blcks	5184000
actionTokenGeneratedByAdminLifespan	blcks	43200
actionTokenGeneratedByUserLifespan	blcks	300
oauth2DeviceCodeLifespan	blcks	600
oauth2DevicePollingInterval	blcks	5
webAuthnPolicyRpEntityName	blcks	keycloak
webAuthnPolicySignatureAlgorithms	blcks	ES256,RS256
webAuthnPolicyRpId	blcks	
webAuthnPolicyAttestationConveyancePreference	blcks	not specified
webAuthnPolicyAuthenticatorAttachment	blcks	not specified
webAuthnPolicyRequireResidentKey	blcks	not specified
webAuthnPolicyUserVerificationRequirement	blcks	not specified
webAuthnPolicyCreateTimeout	blcks	0
webAuthnPolicyAvoidSameAuthenticatorRegister	blcks	false
webAuthnPolicyRpEntityNamePasswordless	blcks	keycloak
webAuthnPolicySignatureAlgorithmsPasswordless	blcks	ES256,RS256
webAuthnPolicyRpIdPasswordless	blcks	
webAuthnPolicyAttestationConveyancePreferencePasswordless	blcks	not specified
webAuthnPolicyAuthenticatorAttachmentPasswordless	blcks	not specified
webAuthnPolicyRequireResidentKeyPasswordless	blcks	Yes
webAuthnPolicyUserVerificationRequirementPasswordless	blcks	required
webAuthnPolicyCreateTimeoutPasswordless	blcks	0
webAuthnPolicyAvoidSameAuthenticatorRegisterPasswordless	blcks	false
cibaBackchannelTokenDeliveryMode	blcks	poll
cibaExpiresIn	blcks	120
cibaInterval	blcks	5
cibaAuthRequestedUserHint	blcks	login_hint
parRequestUriLifespan	blcks	60
firstBrokerLoginFlowId	blcks	c7704f7d-6e59-4cef-9812-2ac2ebb26d2e
_browser_header.xXSSProtection	blcks	1; mode=block
\.


ALTER TABLE public.realm_attribute ENABLE TRIGGER ALL;

--
-- Data for Name: realm_default_groups; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.realm_default_groups DISABLE TRIGGER ALL;

COPY public.realm_default_groups (realm_id, group_id) FROM stdin;
\.


ALTER TABLE public.realm_default_groups ENABLE TRIGGER ALL;

--
-- Data for Name: realm_enabled_event_types; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.realm_enabled_event_types DISABLE TRIGGER ALL;

COPY public.realm_enabled_event_types (realm_id, value) FROM stdin;
\.


ALTER TABLE public.realm_enabled_event_types ENABLE TRIGGER ALL;

--
-- Data for Name: realm_events_listeners; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.realm_events_listeners DISABLE TRIGGER ALL;

COPY public.realm_events_listeners (realm_id, value) FROM stdin;
c98e4221-f981-4c44-9583-8ea686d3acbc	jboss-logging
blcks	jboss-logging
\.


ALTER TABLE public.realm_events_listeners ENABLE TRIGGER ALL;

--
-- Data for Name: realm_localizations; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.realm_localizations DISABLE TRIGGER ALL;

COPY public.realm_localizations (realm_id, locale, texts) FROM stdin;
\.


ALTER TABLE public.realm_localizations ENABLE TRIGGER ALL;

--
-- Data for Name: realm_required_credential; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.realm_required_credential DISABLE TRIGGER ALL;

COPY public.realm_required_credential (type, form_label, input, secret, realm_id) FROM stdin;
password	password	t	t	c98e4221-f981-4c44-9583-8ea686d3acbc
password	password	t	t	blcks
\.


ALTER TABLE public.realm_required_credential ENABLE TRIGGER ALL;

--
-- Data for Name: realm_smtp_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.realm_smtp_config DISABLE TRIGGER ALL;

COPY public.realm_smtp_config (realm_id, value, name) FROM stdin;
blcks	mailpit	host
blcks	no-reply@blcks.local	from
blcks	Solidblocks	fromDisplayName
blcks	1025	port
\.


ALTER TABLE public.realm_smtp_config ENABLE TRIGGER ALL;

--
-- Data for Name: realm_supported_locales; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.realm_supported_locales DISABLE TRIGGER ALL;

COPY public.realm_supported_locales (realm_id, value) FROM stdin;
\.


ALTER TABLE public.realm_supported_locales ENABLE TRIGGER ALL;

--
-- Data for Name: redirect_uris; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.redirect_uris DISABLE TRIGGER ALL;

COPY public.redirect_uris (client_id, value) FROM stdin;
eb6d8340-1a51-4421-84a5-da93d0df6a38	/realms/master/account/*
787040eb-71ba-485d-9a40-f942f6761baf	/realms/master/account/*
8205c0a6-60b1-41fe-acec-1c1ba5098159	/admin/master/console/*
fc6b2c7a-b36d-464f-bb5c-3c2d62aa4584	/realms/blcks/account/*
cb62a428-ef52-427a-9325-a6c36eb4a101	/realms/blcks/account/*
dfff55ee-f6dd-41a1-ad67-62249befee37	/admin/blcks/console/*
6793fcc4-2de6-4a58-962e-37fff70550af	http://localhost:4200/*
\.


ALTER TABLE public.redirect_uris ENABLE TRIGGER ALL;

--
-- Data for Name: required_action_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.required_action_config DISABLE TRIGGER ALL;

COPY public.required_action_config (required_action_id, value, name) FROM stdin;
\.


ALTER TABLE public.required_action_config ENABLE TRIGGER ALL;

--
-- Data for Name: required_action_provider; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.required_action_provider DISABLE TRIGGER ALL;

COPY public.required_action_provider (id, alias, name, realm_id, enabled, default_action, provider_id, priority) FROM stdin;
512139c6-2387-4d55-9d2f-d7a3f00f150a	VERIFY_EMAIL	Verify Email	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	VERIFY_EMAIL	50
6c687dae-aba5-45e3-ad5c-41cbd64af452	UPDATE_PROFILE	Update Profile	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	UPDATE_PROFILE	40
d0162f1c-dbed-4f70-97ae-37398eb81ada	CONFIGURE_TOTP	Configure OTP	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	CONFIGURE_TOTP	10
ed692153-fd69-4627-bfe2-7cfdb7a914ac	UPDATE_PASSWORD	Update Password	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	UPDATE_PASSWORD	30
5c7763ac-95a2-4a5d-8840-1962e45d746d	TERMS_AND_CONDITIONS	Terms and Conditions	c98e4221-f981-4c44-9583-8ea686d3acbc	f	f	TERMS_AND_CONDITIONS	20
21c6a2c5-8312-496f-aac1-2f372c2aae9e	delete_account	Delete Account	c98e4221-f981-4c44-9583-8ea686d3acbc	f	f	delete_account	60
425d9bd6-6768-4eda-a8aa-c3f80274a7b4	delete_credential	Delete Credential	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	delete_credential	110
2c6e55d2-6265-4966-b00a-bdb09a937f7d	update_user_locale	Update User Locale	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	update_user_locale	1000
7979bebf-07e9-4996-8d45-8d95dd4067cc	UPDATE_EMAIL	Update Email	c98e4221-f981-4c44-9583-8ea686d3acbc	f	f	UPDATE_EMAIL	70
265cede7-508d-45c8-b55e-844aa76c0719	CONFIGURE_RECOVERY_AUTHN_CODES	Recovery Authentication Codes	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	CONFIGURE_RECOVERY_AUTHN_CODES	130
f196d2f2-9812-4306-ae6c-8575532dae1f	webauthn-register	Webauthn Register	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	webauthn-register	80
abf5315c-85c9-48c8-bca5-01af7479c52a	webauthn-register-passwordless	Webauthn Register Passwordless	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	webauthn-register-passwordless	90
cb463f6a-894e-4524-9394-e2e055d616a5	VERIFY_PROFILE	Verify Profile	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	VERIFY_PROFILE	100
519279af-01df-4244-ad88-f765b514eff4	idp_link	Linking Identity Provider	c98e4221-f981-4c44-9583-8ea686d3acbc	t	f	idp_link	120
d716d5e1-d2c9-430c-95bc-6cd361090d66	VERIFY_EMAIL	Verify Email	blcks	t	f	VERIFY_EMAIL	50
e49621d3-a7b1-4887-b6f2-4da37022ad50	UPDATE_PROFILE	Update Profile	blcks	t	f	UPDATE_PROFILE	40
4587ddf1-6e83-47ab-82f8-da0d7904e9c6	CONFIGURE_TOTP	Configure OTP	blcks	t	f	CONFIGURE_TOTP	10
43002d67-fccf-428c-a058-cccd12aca489	UPDATE_PASSWORD	Update Password	blcks	t	f	UPDATE_PASSWORD	30
73e3249e-c910-4d85-a066-52d578d9f9c3	TERMS_AND_CONDITIONS	Terms and Conditions	blcks	f	f	TERMS_AND_CONDITIONS	20
bab04982-ae4c-4d6b-bfe9-ef97d03ad9fc	delete_account	Delete Account	blcks	f	f	delete_account	60
f8d805fa-9dcb-4737-a0a5-859c7b187f33	delete_credential	Delete Credential	blcks	t	f	delete_credential	110
f82becab-ef12-42a7-8ad1-057a5b2bc694	update_user_locale	Update User Locale	blcks	t	f	update_user_locale	1000
8d1700e0-24e7-41fa-a092-1b1e773a0c2a	UPDATE_EMAIL	Update Email	blcks	f	f	UPDATE_EMAIL	70
19e60312-c4fa-44f9-893c-b9ae00f4b188	CONFIGURE_RECOVERY_AUTHN_CODES	Recovery Authentication Codes	blcks	t	f	CONFIGURE_RECOVERY_AUTHN_CODES	130
b90386b8-cc84-42fd-80d1-e3bed70ef0d1	webauthn-register	Webauthn Register	blcks	t	f	webauthn-register	80
dd60ae2a-4b15-43a6-aa0a-dbd0de4bfddd	webauthn-register-passwordless	Webauthn Register Passwordless	blcks	t	f	webauthn-register-passwordless	90
afcf354f-18b3-41a4-9fe0-f990d25945a4	VERIFY_PROFILE	Verify Profile	blcks	t	f	VERIFY_PROFILE	100
208ea732-a449-4876-a666-65af0df40624	idp_link	Linking Identity Provider	blcks	t	f	idp_link	120
\.


ALTER TABLE public.required_action_provider ENABLE TRIGGER ALL;

--
-- Data for Name: resource_server_resource; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.resource_server_resource DISABLE TRIGGER ALL;

COPY public.resource_server_resource (id, name, type, icon_uri, owner, resource_server_id, owner_managed_access, display_name) FROM stdin;
\.


ALTER TABLE public.resource_server_resource ENABLE TRIGGER ALL;

--
-- Data for Name: resource_attribute; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.resource_attribute DISABLE TRIGGER ALL;

COPY public.resource_attribute (id, name, value, resource_id) FROM stdin;
\.


ALTER TABLE public.resource_attribute ENABLE TRIGGER ALL;

--
-- Data for Name: resource_policy; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.resource_policy DISABLE TRIGGER ALL;

COPY public.resource_policy (resource_id, policy_id) FROM stdin;
\.


ALTER TABLE public.resource_policy ENABLE TRIGGER ALL;

--
-- Data for Name: resource_server_scope; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.resource_server_scope DISABLE TRIGGER ALL;

COPY public.resource_server_scope (id, name, icon_uri, resource_server_id, display_name) FROM stdin;
\.


ALTER TABLE public.resource_server_scope ENABLE TRIGGER ALL;

--
-- Data for Name: resource_scope; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.resource_scope DISABLE TRIGGER ALL;

COPY public.resource_scope (resource_id, scope_id) FROM stdin;
\.


ALTER TABLE public.resource_scope ENABLE TRIGGER ALL;

--
-- Data for Name: resource_server_perm_ticket; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.resource_server_perm_ticket DISABLE TRIGGER ALL;

COPY public.resource_server_perm_ticket (id, owner, requester, created_timestamp, granted_timestamp, resource_id, scope_id, resource_server_id, policy_id) FROM stdin;
\.


ALTER TABLE public.resource_server_perm_ticket ENABLE TRIGGER ALL;

--
-- Data for Name: resource_uris; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.resource_uris DISABLE TRIGGER ALL;

COPY public.resource_uris (resource_id, value) FROM stdin;
\.


ALTER TABLE public.resource_uris ENABLE TRIGGER ALL;

--
-- Data for Name: revoked_token; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.revoked_token DISABLE TRIGGER ALL;

COPY public.revoked_token (id, expire) FROM stdin;
\.


ALTER TABLE public.revoked_token ENABLE TRIGGER ALL;

--
-- Data for Name: role_attribute; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.role_attribute DISABLE TRIGGER ALL;

COPY public.role_attribute (id, role_id, name, value) FROM stdin;
\.


ALTER TABLE public.role_attribute ENABLE TRIGGER ALL;

--
-- Data for Name: scope_mapping; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.scope_mapping DISABLE TRIGGER ALL;

COPY public.scope_mapping (client_id, role_id) FROM stdin;
787040eb-71ba-485d-9a40-f942f6761baf	2c9faf28-2720-439a-a422-a18041c78404
787040eb-71ba-485d-9a40-f942f6761baf	10693d29-50b0-47ae-aa7a-a9d7ace19a9c
cb62a428-ef52-427a-9325-a6c36eb4a101	e7b880c0-fa3e-4e67-920d-fe1282ca1599
cb62a428-ef52-427a-9325-a6c36eb4a101	702cf409-a77c-4e44-aae3-67150430267a
\.


ALTER TABLE public.scope_mapping ENABLE TRIGGER ALL;

--
-- Data for Name: scope_policy; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.scope_policy DISABLE TRIGGER ALL;

COPY public.scope_policy (scope_id, policy_id) FROM stdin;
\.


ALTER TABLE public.scope_policy ENABLE TRIGGER ALL;

--
-- Data for Name: server_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.server_config DISABLE TRIGGER ALL;

COPY public.server_config (server_config_key, value, version) FROM stdin;
\.


ALTER TABLE public.server_config ENABLE TRIGGER ALL;

--
-- Data for Name: user_attribute; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_attribute DISABLE TRIGGER ALL;

COPY public.user_attribute (name, value, user_id, id, long_value_hash, long_value_hash_lower_case, long_value) FROM stdin;
is_temporary_admin	true	1eb35882-1e71-4f50-a612-a391c0493be3	4e1952e0-662d-4680-9d47-55d985bb2619	\N	\N	\N
\.


ALTER TABLE public.user_attribute ENABLE TRIGGER ALL;

--
-- Data for Name: user_consent; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_consent DISABLE TRIGGER ALL;

COPY public.user_consent (id, client_id, user_id, created_date, last_updated_date, client_storage_provider, external_client_id) FROM stdin;
\.


ALTER TABLE public.user_consent ENABLE TRIGGER ALL;

--
-- Data for Name: user_consent_client_scope; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_consent_client_scope DISABLE TRIGGER ALL;

COPY public.user_consent_client_scope (user_consent_id, scope_id) FROM stdin;
\.


ALTER TABLE public.user_consent_client_scope ENABLE TRIGGER ALL;

--
-- Data for Name: user_federation_provider; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_federation_provider DISABLE TRIGGER ALL;

COPY public.user_federation_provider (id, changed_sync_period, display_name, full_sync_period, last_sync, priority, provider_name, realm_id) FROM stdin;
\.


ALTER TABLE public.user_federation_provider ENABLE TRIGGER ALL;

--
-- Data for Name: user_federation_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_federation_config DISABLE TRIGGER ALL;

COPY public.user_federation_config (user_federation_provider_id, value, name) FROM stdin;
\.


ALTER TABLE public.user_federation_config ENABLE TRIGGER ALL;

--
-- Data for Name: user_federation_mapper; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_federation_mapper DISABLE TRIGGER ALL;

COPY public.user_federation_mapper (id, name, federation_provider_id, federation_mapper_type, realm_id) FROM stdin;
\.


ALTER TABLE public.user_federation_mapper ENABLE TRIGGER ALL;

--
-- Data for Name: user_federation_mapper_config; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_federation_mapper_config DISABLE TRIGGER ALL;

COPY public.user_federation_mapper_config (user_federation_mapper_id, value, name) FROM stdin;
\.


ALTER TABLE public.user_federation_mapper_config ENABLE TRIGGER ALL;

--
-- Data for Name: user_group_membership; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_group_membership DISABLE TRIGGER ALL;

COPY public.user_group_membership (group_id, user_id, membership_type) FROM stdin;
9867a51d-937a-4fe7-a20e-a82fedb33956	e7d1205f-eaa8-426f-b2c0-1aa3e3017ed2	UNMANAGED
\.


ALTER TABLE public.user_group_membership ENABLE TRIGGER ALL;

--
-- Data for Name: user_required_action; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_required_action DISABLE TRIGGER ALL;

COPY public.user_required_action (user_id, required_action) FROM stdin;
\.


ALTER TABLE public.user_required_action ENABLE TRIGGER ALL;

--
-- Data for Name: user_role_mapping; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.user_role_mapping DISABLE TRIGGER ALL;

COPY public.user_role_mapping (role_id, user_id) FROM stdin;
504b5f1b-b8e4-40c6-a3dc-9f1bc0f187b3	1eb35882-1e71-4f50-a612-a391c0493be3
045ed76c-6d1f-47c1-877d-2e400d160205	1eb35882-1e71-4f50-a612-a391c0493be3
26524c76-16af-4d26-b6cc-ef6702a93faa	e7d1205f-eaa8-426f-b2c0-1aa3e3017ed2
\.


ALTER TABLE public.user_role_mapping ENABLE TRIGGER ALL;

--
-- Data for Name: web_origins; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.web_origins DISABLE TRIGGER ALL;

COPY public.web_origins (client_id, value) FROM stdin;
8205c0a6-60b1-41fe-acec-1c1ba5098159	+
dfff55ee-f6dd-41a1-ad67-62249befee37	+
6793fcc4-2de6-4a58-962e-37fff70550af	http://localhost:4200
\.


ALTER TABLE public.web_origins ENABLE TRIGGER ALL;

--
-- Data for Name: workflow_state; Type: TABLE DATA; Schema: public; Owner: keycloak
--

ALTER TABLE public.workflow_state DISABLE TRIGGER ALL;

COPY public.workflow_state (execution_id, resource_id, workflow_id, workflow_provider_id, resource_type, scheduled_step_id, scheduled_step_timestamp) FROM stdin;
\.


ALTER TABLE public.workflow_state ENABLE TRIGGER ALL;

--
-- PostgreSQL database dump complete
--

\unrestrict BhvfUSToGzU7CDnSYl5vdJZddwDuJkDCKVaN1YTM3soHslMhNULdNlYGIirFKT1

