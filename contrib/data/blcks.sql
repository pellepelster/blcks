--
-- PostgreSQL database dump
--

\restrict PH3Bxx1alqgjgHTNxwQxxMgc7eM3dznZPsyrYn1G0c2bGez4G2VeeV4eRJqFppM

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
-- Data for Name: tenants; Type: TABLE DATA; Schema: public; Owner: postgres
--

SET SESSION AUTHORIZATION DEFAULT;

ALTER TABLE public.tenants DISABLE TRIGGER ALL;

COPY public.tenants (id, resource_id, name, created, updated) FROM stdin;
01a0156f-3aea-7fb5-a800-b149de85a5cc	5dxqfuhliraf	tenant1	2026-08-18 15:13:26.257165+00	\N
\.


ALTER TABLE public.tenants ENABLE TRIGGER ALL;

--
-- Data for Name: environments; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.environments DISABLE TRIGGER ALL;

COPY public.environments (id, resource_id, public_default, name, tenant, created, updated) FROM stdin;
01a0156f-3b03-729b-8598-5decbf2d312b	tvut32wka78q	t	default	01a0156f-3aea-7fb5-a800-b149de85a5cc	2026-08-18 15:13:26.279565+00	\N
\.


ALTER TABLE public.environments ENABLE TRIGGER ALL;

--
-- Data for Name: resource_groups; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.resource_groups DISABLE TRIGGER ALL;

COPY public.resource_groups (id, resource_id, name, tenant, created, updated) FROM stdin;
01a0156f-3aff-7edc-9cae-2a48ddc19831	1k6gjdiwhkz0	default	01a0156f-3aea-7fb5-a800-b149de85a5cc	2026-08-18 15:13:26.271986+00	\N
\.


ALTER TABLE public.resource_groups ENABLE TRIGGER ALL;

--
-- Data for Name: services; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.services DISABLE TRIGGER ALL;

COPY public.services (id, resource_id, name, type, resource_group, created, updated, deleted) FROM stdin;
01a01575-e6f5-7b89-99e2-ef3c8936921c	3mq4gzndt5km	export-check-1787066442517	pages	01a0156f-3aff-7edc-9cae-2a48ddc19831	2026-08-18 15:20:43.509818+00	\N	\N
\.


ALTER TABLE public.services ENABLE TRIGGER ALL;

--
-- Data for Name: deployments; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.deployments DISABLE TRIGGER ALL;

COPY public.deployments (id, resource_id, environment, service, version, superseded_by, created, updated) FROM stdin;
01a01575-e70a-70ff-8fd2-a67d31cf2172	pjpv895fdfay	01a0156f-3b03-729b-8598-5decbf2d312b	01a01575-e6f5-7b89-99e2-ef3c8936921c	0	\N	2026-08-18 15:20:43.530447+00	\N
\.


ALTER TABLE public.deployments ENABLE TRIGGER ALL;

--
-- Data for Name: providers; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.providers DISABLE TRIGGER ALL;

COPY public.providers (id, name, type, created, updated) FROM stdin;
\.


ALTER TABLE public.providers ENABLE TRIGGER ALL;

--
-- Data for Name: server_types; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.server_types DISABLE TRIGGER ALL;

COPY public.server_types (id, name, provider, cpus, memory, disk_size, disk_type, created, updated) FROM stdin;
\.


ALTER TABLE public.server_types ENABLE TRIGGER ALL;

--
-- Data for Name: servers; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.servers DISABLE TRIGGER ALL;

COPY public.servers (id, resource_id, name, server_type, tenant, environment, created, updated, ip_address_v4, ip_address_v6, deployment) FROM stdin;
\.


ALTER TABLE public.servers ENABLE TRIGGER ALL;

--
-- Data for Name: users; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.users DISABLE TRIGGER ALL;

COPY public.users (id, resource_id, name, keycloak_sub, created, tenant) FROM stdin;
01a0156f-3bde-7fe4-ae65-d72899d77f3c	93td5iqm13gz	tenant1	e7d1205f-eaa8-426f-b2c0-1aa3e3017ed2	2026-08-18 15:13:26.495006+00	01a0156f-3aea-7fb5-a800-b149de85a5cc
\.


ALTER TABLE public.users ENABLE TRIGGER ALL;

--
-- Data for Name: activity_log; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.activity_log DISABLE TRIGGER ALL;

COPY public.activity_log (id, tenant, resource_group, environment, service, deployment, server, actor, line, "timestamp", severity) FROM stdin;
01a0156f-3afc-709c-ba1d-7db4e39e248b	01a0156f-3aea-7fb5-a800-b149de85a5cc	\N	\N	\N	\N	\N	\N	tenant 'tenant1' created	2026-08-18 15:13:26.268442+00	info
01a0156f-3bdb-708d-974e-c4cf73c60792	01a0156f-3aea-7fb5-a800-b149de85a5cc	\N	01a0156f-3b03-729b-8598-5decbf2d312b	\N	\N	\N	\N	environment 'default' created	2026-08-18 15:13:26.491057+00	info
01a01575-e70d-7cad-9c37-40b946db9897	01a0156f-3aea-7fb5-a800-b149de85a5cc	01a0156f-3aff-7edc-9cae-2a48ddc19831	01a0156f-3b03-729b-8598-5decbf2d312b	01a01575-e6f5-7b89-99e2-ef3c8936921c	01a01575-e70a-70ff-8fd2-a67d31cf2172	\N	01a0156f-3bde-7fe4-ae65-d72899d77f3c	created deployment for service 'export-check-1787066442517' (pjpv895fdfay)	2026-08-18 15:20:43.533831+00	info
\.


ALTER TABLE public.activity_log ENABLE TRIGGER ALL;

--
-- Data for Name: configuration_values; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.configuration_values DISABLE TRIGGER ALL;

COPY public.configuration_values (id, entity, version, name, "timestamp", config_value) FROM stdin;
01a01575-e6f9-7551-95e7-49a2b7a0a0e8	01a01575-e6f5-7b89-99e2-ef3c8936921c	0	configuration	2026-08-18 15:20:43.513443+00	{}
\.


ALTER TABLE public.configuration_values ENABLE TRIGGER ALL;

--
-- Data for Name: databasechangelog; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.databasechangelog DISABLE TRIGGER ALL;

COPY public.databasechangelog (id, author, filename, dateexecuted, orderexecuted, exectype, md5sum, description, comments, tag, liquibase, contexts, labels, deployment_id) FROM stdin;
initial-blcks-schema	pelle	db/changelog/db.changelog-master.yaml	2026-08-18 17:12:58.377869	1	EXECUTED	9:c77758485b78ce2a0fac0ba1b07b7326	createTable tableName=shedlock; createTable tableName=tenants; createIndex indexName=idx_tenants_name, tableName=tenants; createIndex indexName=idx_tenants_resource_id, tableName=tenants; createTable tableName=configuration_values; sql; createTabl...		\N	4.31.1	\N	\N	7065977809
takeouts	pelle	db/changelog/db.changelog-master.yaml	2026-08-18 17:12:58.392688	2	EXECUTED	9:8d22909da0a1be85b8cc1bd497c672ad	createTable tableName=takeouts; createIndex indexName=idx_takeouts_resource_id, tableName=takeouts; createIndex indexName=idx_takeouts_deployment, tableName=takeouts; createIndex indexName=idx_takeouts_status_created, tableName=takeouts; sql		\N	4.31.1	\N	\N	7065977809
\.


ALTER TABLE public.databasechangelog ENABLE TRIGGER ALL;

--
-- Data for Name: databasechangeloglock; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.databasechangeloglock DISABLE TRIGGER ALL;

COPY public.databasechangeloglock (id, locked, lockgranted, lockedby) FROM stdin;
1	f	\N	\N
\.


ALTER TABLE public.databasechangeloglock ENABLE TRIGGER ALL;

--
-- Data for Name: domains; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.domains DISABLE TRIGGER ALL;

COPY public.domains (id, name, resource_id, tenant, created, updated, service) FROM stdin;
\.


ALTER TABLE public.domains ENABLE TRIGGER ALL;

--
-- Data for Name: entity_health; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.entity_health DISABLE TRIGGER ALL;

COPY public.entity_health (id, entity, status, "timestamp") FROM stdin;
01a0156f-3c47-7153-bc57-33a0827552e6	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:13:26.599105+00
01a01570-9b86-783e-91e7-b44a9f68c235	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:14:56.518523+00
01a01571-10bb-7e75-a6aa-0a24560b6336	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:15:26.523948+00
01a0156f-3c47-7085-bc56-54ebf15832c2	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:13:26.599082+00
01a0156f-b161-7c50-b8e8-7745726bd112	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:13:56.577922+00
01a0156f-b191-7274-b23f-50d54ab987a8	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:13:56.625295+00
01a01570-2677-7cc3-bdfa-5ce4e87dc1cd	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:14:26.551848+00
01a01570-267d-7c5f-83ce-e9445e031ef5	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:14:26.558483+00
01a01570-9b86-773c-91e6-97555dc5632e	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:14:56.518509+00
01a01571-10bd-7f6f-a4bc-e6cd7fca1aa5	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:15:26.526019+00
01a01571-85de-7d16-97cd-f05659b13828	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:15:56.510827+00
01a01571-85df-7d9f-b794-94c94cbd521a	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:15:56.511859+00
01a01571-fb18-70fd-8e25-4a8d0d9c10ff	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:16:26.520085+00
01a01571-fb18-7f20-8e26-2fa05a2dfc35	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:16:26.520985+00
01a01572-703b-7d01-9cb4-f88fe188411d	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:16:56.50785+00
01a01572-703f-7677-8233-f7e1dd0b2bc2	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:16:56.511414+00
01a01574-ba3f-773e-8c92-43d237d2bc4c	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:19:26.527468+00
01a01574-ba49-748d-8619-e6d525b8ca4c	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:19:26.537307+00
01a01575-2f6b-7d73-a858-fa424ff2690e	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:19:56.523885+00
01a01575-2f6d-7014-b9a6-1cc1f15e89de	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:19:56.525065+00
01a01575-a49c-7c53-b151-3636d4eb3597	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:20:26.524884+00
01a01575-a49e-789c-90fd-6237d2f660d0	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:20:26.526605+00
01a01575-e728-7116-8ec1-a42ad1683feb	01a01575-e6f5-7b89-99e2-ef3c8936921c	healthy	2026-08-18 15:20:43.560084+00
01a01576-19c1-7ab4-89f8-24ab8d8e4bed	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:20:56.513727+00
01a01576-19c3-7229-9303-11b0a116bf51	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:20:56.515186+00
01a01576-5c58-70d5-8420-3d27e42b8d47	01a01575-e6f5-7b89-99e2-ef3c8936921c	healthy	2026-08-18 15:21:13.560077+00
01a01576-8efb-75c1-b76b-6c03011b42be	01a0156f-3aea-7fb5-a800-b149de85a5cc	healthy	2026-08-18 15:21:26.523403+00
01a01576-8efc-7065-8deb-05e9640bc24d	01a0156f-3b03-729b-8598-5decbf2d312b	healthy	2026-08-18 15:21:26.52406+00
\.


ALTER TABLE public.entity_health ENABLE TRIGGER ALL;

--
-- Data for Name: entity_status; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.entity_status DISABLE TRIGGER ALL;

COPY public.entity_status (id, entity, status, "timestamp") FROM stdin;
01a0156f-3c60-7792-b996-1dbed0a70f54	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:13:26.624517+00
01a0156f-3c60-7c8d-b997-841dd9b83db4	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:13:26.624806+00
01a0156f-b196-7022-8501-632d46815375	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:13:56.630171+00
01a0156f-b1b4-78b4-b8e0-f162bd980e23	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:13:56.660712+00
01a01570-268a-70a3-bfd8-ba3e65183480	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:14:26.570087+00
01a01570-268f-792a-89eb-487e2ee5f228	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:14:26.575592+00
01a01570-9b87-7653-83e4-c3ca803cae03	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:14:56.519407+00
01a01570-9b88-726a-9c21-446dd4933db9	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:14:56.520172+00
01a01571-10bd-7cc2-a4bb-169bf18ddd58	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:15:26.52582+00
01a01571-10c0-796c-a13d-940138983669	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:15:26.528633+00
01a01571-85dc-7edb-aaa7-f645cf54acc4	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:15:56.508955+00
01a01571-85e4-702e-8103-d7e95d21bd4b	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:15:56.516034+00
01a01571-fb1a-737f-8ae8-cfa148001b2a	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:16:26.522252+00
01a01571-fb1a-76a7-8ae9-414c35f30290	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:16:26.522433+00
01a01572-703b-7dae-9cb5-756939950ac6	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:16:56.507863+00
01a01572-703c-769d-96e9-8557bd056038	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:16:56.508423+00
01a01574-ba40-7760-b642-05ac5763e7d1	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:19:26.52848+00
01a01574-ba4b-7b40-af65-8188a936d3c5	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:19:26.539725+00
01a01575-2f6d-7249-b9a7-7c889b6548ad	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:19:56.525168+00
01a01575-2f78-7a4a-a93e-717b7a5d1b89	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:19:56.536691+00
01a01575-a49e-7af0-90fe-fe6310c3b07a	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:20:26.526718+00
01a01575-a49e-7fae-90ff-3a4dd0c604c1	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:20:26.527023+00
01a01575-e727-7c98-af3b-90a0593692d0	01a01575-e6f5-7b89-99e2-ef3c8936921c	ok	2026-08-18 15:20:43.559816+00
01a01575-e9a4-7efe-80f6-3aa3fb77ecad	01a01575-e985-7e7d-8984-b2871a68feab	finished	2026-08-18 15:20:44.196966+00
01a01576-19c3-73a7-9304-18b80787df03	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:20:56.51526+00
01a01576-19c3-744d-9305-794d0ce99e9b	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:20:56.515288+00
01a01576-5c5a-719b-a520-85a868001688	01a01575-e6f5-7b89-99e2-ef3c8936921c	ok	2026-08-18 15:21:13.562192+00
01a01576-5d76-7914-9f80-0a3370478e45	01a01576-5d5c-71ff-af42-7ce6bfa3c521	finished	2026-08-18 15:21:13.846595+00
01a01576-8efc-7591-8dec-2afab86588f8	01a0156f-3aea-7fb5-a800-b149de85a5cc	ok	2026-08-18 15:21:26.524376+00
01a01576-8efe-7faf-ae45-2f3d7b3a3124	01a0156f-3b03-729b-8598-5decbf2d312b	ok	2026-08-18 15:21:26.527041+00
\.


ALTER TABLE public.entity_status ENABLE TRIGGER ALL;

--
-- Data for Name: secrets; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.secrets DISABLE TRIGGER ALL;

COPY public.secrets (id, name, environment, server, provider, service, generation, ciphertext, salt, key_version, retired, created, updated) FROM stdin;
01a0156f-3b86-7945-8abd-98477686b527	ssh-private-key	01a0156f-3b03-729b-8598-5decbf2d312b	\N	\N	\N	1	L8ZuwEpDSYh/Av01gqyALFYOLkw07/6D9gOhtSCiGcAHns1L6ckLkrXt0p001k8KIUmR9Lhm1GDzkVhg4EW5p1p57LHlZ4gvd36zIIjHdylv13zHevYxTNgrjbiZ/7b57iJ0sdNRomAUDa3sshKNfTXikNDErbve2pkL/Qx8P5B8cOA40JqE3ZJD8vbeKzC/UEs9P1aq8nDjewo1qjvozs88TDUs7pLIiZqObTmdTr5jFpQA80MdOEZjNzmvV+niuFXUwsG6i3c5S2GNrbZAZWBm1Ib0BV4hRzysjQCQMxUvLjhlGfDa/Da1XmZtYxdTVm2d3OPBm72IiL1b3+QnfhlHyBek7AEvKpldtATrVXOO4+pbWBOWeWxtU/8PWCA4e0Oal6OoDvoHfK6QMub/mQ5jv/2JROI+YAxO2YkfrdAhF1yL5Ul+b3SnqOK3/IYFDs2b+uwxdLxKgfBBXHO3tJgNMEpPyySYkgv2T8WpSNNuMRer/POjbqDDoFze4h8y2a8rMUQvozMNRnO5yB3u/1WgKJXWxk9u/eXEa6AbVUU6JSM=	9e6bc9bfd98a6523a95629e756726b8f	1	\N	2026-08-18 15:13:26.406638+00	\N
01a0156f-3b8f-7809-b278-19b67cbc00c6	ssh-public-key	01a0156f-3b03-729b-8598-5decbf2d312b	\N	\N	\N	1	73nZSrAp3YXuN3uV+VhmRsQlMl6d9iV/KSHMFoMjsVn8rm/xc+Sld0vhKExLTpruD4y3BmoV4I1EQxuSuiZasejhXkxa0HJ8aYv+rn0XXywLGzJnXi67BWqEgGDFXsmIt+0mBHhwtDfCJEnTtW6Oow==	2d36a5ea10203139557fe9b93618740f	1	\N	2026-08-18 15:13:26.415524+00	\N
01a0156f-3bca-7582-b1fc-13677c24116d	client-root-ca-private-key	01a0156f-3b03-729b-8598-5decbf2d312b	\N	\N	\N	1	wQ/K9egiR5rmLU8NKcNGmQvy3gVNl9nbLA9RCO3AkU/Q9YfMAZ8XJXYOyFoKlrYt9kf6w3n5iVd8Kysq587yru2xpFj8ZMd2GoMCQoOPmwPNKGBw30pSoXrI+iEXyVEyK6+kfpHZPpFh55zW70bj6rVUAqEFM2tzXPODR5eM3H5UDqI/Lml+wS8fumT1KAnHKMm22j/vXPXBvMsrSNm3RPI59PixNbtMHxKP/1Ufk5fsSBiCrBJomu2mFnoRd+gPu4tyHL8r1UyAfUND54uaIjLdt3DyJ/gRcxwcaS1qQJvLXUTrlVlz1zLlyymfQR0tmWHNIuyiHtvZc2BDI6JNAWdVug==	4e1e36b61e236d5f13ef3978234ec3c5	1	\N	2026-08-18 15:13:26.474373+00	\N
01a0156f-3bce-7774-933c-226f443ac51a	client-root-ca-certificate	01a0156f-3b03-729b-8598-5decbf2d312b	\N	\N	\N	1	8Nm2/MSPSvJURxYCcK2nTZ6w1uEJu3UjwRGN9Kb2h1g8LDfE8uqJ37yWbqKHxrHx0h2dKuQXUG2rS6p9/pAHOCvgQyX9CQBkwuRskWdg+z5jpV1C2lzG/+hhAEHANJwTXuSViXQ7+84cR2aNdwZLhjOjNlrNPDL7l5fzss+QcQQDgMJLzeYnXd8fYZcS/KcHqg7BeLBzVUJn8Z6oIl7CwCXOMUZns2nrdf2ei4QkwImMqiYoQh+GYLFsn+0sXwHNIpc86GbO+VLBXG7Wek4jSlB2buUvWdiD0rrLcOCwfDj/yOeRak3YAWHVmZ2tz2keMjEBd6n+YMLxQjrzgNgpiYHqN9FDn9KlgB2FwCxDQRxGsLhIwsusaD/H8d2hQ0GNe5x8Or/YKH4YGQdXqUK+DtyiOdftB58B+PA65US9V+g079A4yMGSCSEBqlCEI6lhdNFyzXq1wgMh7wdWZF28XBNTGaaJVSYEUzETLZ/x7MvpcvhE/5T5Q31ExEdFY5+8ozc9qIJocbS3j6Z3+c0LHgDZ+aGzhB5XZ+ZSBDRs8hFv7saoSr76nAs0CUweRhyy9sKVhY1BQKkBIwKrzBVJb47TJ61wEIaMjcroSlnmawToB5GGM/AGu2Ka0ySjPMgbQTos9unITlt2scgdt7/bzbLtCljtFT3mvJfvxk87Pr+qCCmhT6zmRRMRlAkGCwWEXG5Vg/Sb+jF06cCroDPlctSlZdrk5DSD1b1BZUHjpnUuxHrHZZKuxnqdhTphVIacKiy4P7NhcQYuEUXNzyFxG3uT4dp1ttL1EXQtCEKIc3xQXbEM1Xu+	66674d040cb55ee7d0472044a25afa37	1	\N	2026-08-18 15:13:26.478477+00	\N
01a0156f-3bd3-75ee-b293-93b5807ca986	server-root-ca-private-key	01a0156f-3b03-729b-8598-5decbf2d312b	\N	\N	\N	1	UVxju9NLNm/rDYybUftxuf8sbn+B0aMxLbXKK/ECflZzsMOEnJA+0tK/PCr9yBhQLbKrdcwJKjUjZMKGhlPAgORJlSX4z+ijAOPtgkG7V40lty0Zo+emlhmk2YWp2MBMvYzo66ulYuFhPeajH4pos4pSF9Mw1S2swT5V5jjn4n7Yn+50KrQSlNLf461eUnbjCsHENR93TJhr+iOQ7JqPQZLdMVAwUeZRZmDlD9ACW0NsdfdlAQlfNWNRAvtjFN2g+r4Szl3jlkwhfOSRPFHDKEtGcEootsFLwo/BJBazj/U/6eKiOeaEKteI9XF+d2jlSuKGwJ/2rShG5oCnacaXNuvgUg==	bceca5fdab010597cf071d285c377914	1	\N	2026-08-18 15:13:26.483383+00	\N
01a0156f-3bd6-77dc-b954-c946258ac4f1	server-root-ca-certificate	01a0156f-3b03-729b-8598-5decbf2d312b	\N	\N	\N	1	MZk4j+yF9AuW3vUzLOlmFRxyeL4xzxiZ5YOULyRBYJL2dHrVl68FPPN5JqMzshA9Jd3r0KvRRie4gRdYIajSwzlg6nEufQUZM+hET9qivvWARu7kdASuUvh5/4KsZW4md9JJP4NiJyefJunDTvyX4Q6jzIoaRplJHR6mENA7IsLfYA/MTBjT+vqkn/4gbMO8ARmA30lV81EM9lCVzHmZi8TJXqQEZKNZ690Bgs2BLRhp2O8MY4DlFvBfW3OqS+Zf9iMMTY7Hlj4X8zY2wv2yiY+4uivis9TvmRcH1M6L8RzFTN5PEqqi8RNBnt7EExvno/fHAS13a2pHoPQ38sOQvpXdm6d5FB81higbjbKIQS/T7rML4j19Mg+Qx54/BwkxxraaeiKSLsd94+cjMkNPNritY2QGnuN/PxemUWATFtxI4hAZpLp3EBavngFstDvU+2H84YOgUpKsxemGBzs8MQrhrc7go8l6tdUUDea4McRAUjc52JSbaMZShHyKF8PS0Gm7JHxbUH1F3w8q+7GuPv6gNc6eF/d0rXAH8h2O8b51A342HZriaeues88OqnBvZIMAd6SiQcVZ6nWSRsqIr5Wb2ud0i72AwbBXFve9qcCICWCkEvsRXqEP/EhgDVZ5VuB92/j2y6ekG8L/TObNobozZVHxTrSCUvZUlQbKV+HeUnGbHVqrFQ3gaT7tO9H/fYYL8NWt9EnYXtnafmzKHSOj2ueB6yR4mjd5W+5uAazeh3tlwZoTEnJeNxGNwnqT9eiJ5DwCM9byUoajknRGsOWUlyojhXV39Byr4cZGQ/+vrxzRzqnr	c3c9ac9bbadae59926a249b5a7d43793	1	\N	2026-08-18 15:13:26.486501+00	\N
01a0156f-3bda-7200-8b39-6eeb2ca1acce	backup-encryption-key	01a0156f-3b03-729b-8598-5decbf2d312b	\N	\N	\N	1	MfYHtd/X0D5nb1bAIGgRKfw1ZQ3F2fBOEgwRdJY37XTNVQcGxrQBmSSxxs3UrtKkjodc/Wgesnmtz79R/gaOXSyXGm1T3XUJvrcNtDcTedAZhKzR32+Qwgp91R6lvnuI	b3b1f8de83f188fbb39ca3d174f17727	1	\N	2026-08-18 15:13:26.490136+00	\N
01a01575-e6ff-739c-b845-f5ed92d10659	access-key	\N	\N	\N	01a01575-e6f5-7b89-99e2-ef3c8936921c	1	yMjGpC9deaXBUbFVxv2oRZEo5rUW6R6P4R6Ma+MMHEWfOYgpDnGvs0uV/wyhcm5rDyvkyAL6TISySHL55o1L/G/C1MMYONPgM5OY	fceed8f91ca5724165b382750ca71900	1	\N	2026-08-18 15:20:43.519267+00	\N
01a01575-e703-7c19-bc4e-df5d7b95c579	secret-key	\N	\N	\N	01a01575-e6f5-7b89-99e2-ef3c8936921c	1	TisVHZICIOnR26V5yB/R1tamI09LnDrbRAQ7hHA/0oLmwRI4rpWVeQHqcoXvQUBZiG4hmvKmkGkFEbgErb75uUOWoLm8IasFydLZ	b856d8fd5bc05cd031e15e9514c9603f	1	\N	2026-08-18 15:20:43.523797+00	\N
\.


ALTER TABLE public.secrets ENABLE TRIGGER ALL;

--
-- Data for Name: shedlock; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.shedlock DISABLE TRIGGER ALL;

COPY public.shedlock (name, locked_by, lock_until, locked_at) FROM stdin;
healthcheck-01a01575-e6f5-7b89-99e2-ef3c8936921c	fry	2026-08-18 17:21:13.561	2026-08-18 17:21:13.557
01a01575-e6f5-7b89-99e2-ef3c8936921c	fry	2026-08-18 17:21:13.563	2026-08-18 17:21:13.557
takeout-01a01575-e6f5-7b89-99e2-ef3c8936921c	fry	2026-08-18 17:21:13.848	2026-08-18 17:21:13.829
healthcheck-01a0156f-3aea-7fb5-a800-b149de85a5cc	fry	2026-08-18 17:21:26.525	2026-08-18 17:21:26.512
01a0156f-3aea-7fb5-a800-b149de85a5cc	fry	2026-08-18 17:21:26.526	2026-08-18 17:21:26.508
healthcheck-01a0156f-3b03-729b-8598-5decbf2d312b	fry	2026-08-18 17:21:26.526	2026-08-18 17:21:26.51
01a0156f-3b03-729b-8598-5decbf2d312b	fry	2026-08-18 17:21:26.529	2026-08-18 17:21:26.512
\.


ALTER TABLE public.shedlock ENABLE TRIGGER ALL;

--
-- Data for Name: takeouts; Type: TABLE DATA; Schema: public; Owner: postgres
--

ALTER TABLE public.takeouts DISABLE TRIGGER ALL;

COPY public.takeouts (id, resource_id, deployment, status, path, size_bytes, sha256, error, created, started, finished, updated) FROM stdin;
01a01575-e985-7e7d-8984-b2871a68feab	bmpds2r44e1y	01a01575-e70a-70ff-8fd2-a67d31cf2172	finished	tenants/5dxqfuhliraf/takeouts/01a01575-e985-7e7d-8984-b2871a68feab.zip	305	3765d4f3094c827238530ccee60eb301f10594ed185e2a645dac796a47158aa0	\N	2026-08-18 15:20:44.166006+00	2026-08-18 15:20:44.181189+00	2026-08-18 15:20:44.19397+00	2026-08-18 15:20:44.193933+00
01a01576-5d5c-71ff-af42-7ce6bfa3c521	klo1ieorjzmz	01a01575-e70a-70ff-8fd2-a67d31cf2172	finished	tenants/5dxqfuhliraf/takeouts/01a01576-5d5c-71ff-af42-7ce6bfa3c521.zip	305	d8679122670fd4719f6916ff74abf201549f7e261738ee94286f6380d86f193c	\N	2026-08-18 15:21:13.820215+00	2026-08-18 15:21:13.832024+00	2026-08-18 15:21:13.843627+00	2026-08-18 15:21:13.843589+00
\.


ALTER TABLE public.takeouts ENABLE TRIGGER ALL;

--
-- PostgreSQL database dump complete
--

\unrestrict PH3Bxx1alqgjgHTNxwQxxMgc7eM3dznZPsyrYn1G0c2bGez4G2VeeV4eRJqFppM

