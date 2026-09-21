# Tutorial: deploy example application with a database

wuphf is an example Spring Boot application that counts site visits. Without a database, it keeps the
count in memory. When it is linked to a PostgreSQL database, it keeps the count in the database.

Download the application archive: [java-spring-wuphf.zip]({{downloadBaseUrl}}/java-spring-wuphf.zip).

## 1. Create service1

1. Open [Services](/services) and select **Create service**.
2. Select **Java Spring**.
3. Enter the name `service1`.
4. Add a port: `8080`, protocol `http`, **Public** on.
5. Select **Create service**.

## 2. Upload the artifact

1. On the page of `service1`, select **Edit**.
2. In **Application archive**, select **Upload a file** and select `java-spring-wuphf.zip`.
3. Save the configuration.

## 3. Deploy

1. Select **Deploy...** and the environment `default`.
2. Select a server type. The first deployment creates the server.
3. Select **Deploy version ...**.

## 4. Wait for the deployment and the endpoint

1. Open [Deployments](/deployments). Wait until `service1` shows the status `idle` and the health
   `healthy`.
2. On the page of `service1`, open the **Endpoints** tab.
3. Open the address. wuphf shows the visit count, kept in memory.

## 5. Create the database instance

1. Open [Services](/services) and select **Create service**.
2. Select **PostgreSQL**.
3. Enter the name `database1`.

The name must be `database1`: wuphf reads the variables `BLCKS_DATABASE1_*`.

## 6. Create the wuphf database

1. In **Databases**, add a database with the name `wuphf`.
2. Select **Create service**.
3. Select **Deploy...**, the environment `default` and a server type, then **Deploy version ...**.
4. Wait until `database1` shows the status `idle` and the health `healthy`.

## 7. Link the database to service1

1. On the page of `service1`, select **Edit**.
2. In **Links**, select **Add link** and select `database1`.
3. Select the variable groups **Connection** and **Database 'wuphf'**, then **Link**.
4. Save the configuration.

## 8. Deploy service1 again

1. On the page of `service1`, select **Deploy...** and the environment `default`.
2. Select **Deploy version ...**. The deployment uses the server that `service1` already has.
3. When the deployment is `idle`, open the endpoint again. wuphf now keeps the count in the
   database, and the count stays after a restart.
