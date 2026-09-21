# Tutorial: wuphf mit Datenbank ausrollen

wuphf ist eine Spring Boot Beispielanwendung, die Besuche zählt. Ohne Datenbank hält sie den
Zähler im Speicher. Mit einer verlinkten PostgreSQL-Datenbank speichert sie ihn in der Datenbank.

Laden Sie das Anwendungsarchiv herunter: [java-spring-wuphf.zip]({{downloadBaseUrl}}/java-spring-wuphf.zip).

## 1. service1 erstellen

1. Öffnen Sie [Services](/services) und wählen Sie **Service erstellen**.
2. Wählen Sie **Java Spring**.
3. Geben Sie den Namen `service1` ein.
4. Fügen Sie einen Port hinzu: `8080`, Protokoll `http`, **Öffentlich** an.
5. Wählen Sie **Service erstellen**.

## 2. Artefakt hochladen

1. Wählen Sie auf der Seite von `service1` **Bearbeiten**.
2. Wählen Sie bei **Anwendungsarchiv** **Datei hochladen** und dann `java-spring-wuphf.zip`.
3. Speichern Sie die Konfiguration.

## 3. Ausrollen

1. Wählen Sie **Ausrollen...** und das Environment `default`.
2. Wählen Sie einen Servertyp. Das erste Deployment erstellt den Server.
3. Wählen Sie **Version ... ausrollen**.

## 4. Auf Deployment und Endpunkt warten

1. Öffnen Sie [Deployments](/deployments). Warten Sie, bis `service1` den Status `ruhend` und die
   Verfügbarkeit `verfügbar` zeigt.
2. Öffnen Sie auf der Seite von `service1` den Tab **Endpunkte**.
3. Öffnen Sie die Adresse. wuphf zeigt den Besuchszähler, gehalten im Speicher.

## 5. Datenbankinstanz erstellen

1. Öffnen Sie [Services](/services) und wählen Sie **Service erstellen**.
2. Wählen Sie **PostgreSQL**.
3. Geben Sie den Namen `database1` ein.

Der Name muss `database1` sein: wuphf liest die Variablen `BLCKS_DATABASE1_*`.

## 6. wuphf-Datenbank erstellen

1. Fügen Sie bei **Datenbanken** eine Datenbank mit dem Namen `wuphf` hinzu.
2. Wählen Sie **Service erstellen**.
3. Wählen Sie **Ausrollen...**, das Environment `default` und einen Servertyp, dann **Version ... ausrollen**.
4. Warten Sie, bis `database1` den Status `ruhend` und die Verfügbarkeit `verfügbar` zeigt.

## 7. Datenbank mit service1 verlinken

1. Wählen Sie auf der Seite von `service1` **Bearbeiten**.
2. Wählen Sie bei **Links** **Link hinzufügen** und dann `database1`.
3. Wählen Sie die Variablengruppen **Connection** und **Database 'wuphf'**, dann **Verlinken**.
4. Speichern Sie die Konfiguration.

## 8. service1 erneut ausrollen

1. Wählen Sie auf der Seite von `service1` **Ausrollen...** und das Environment `default`.
2. Wählen Sie **Version ... ausrollen**. Das Deployment nutzt den Server, den `service1` schon hat.
3. Wenn das Deployment `ruhend` ist, öffnen Sie den Endpunkt erneut. wuphf speichert den Zähler jetzt
   in der Datenbank, und der Zähler bleibt nach einem Neustart erhalten.
