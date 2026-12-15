# TraceForge investigation workspace

## Start

Install Java 17 or newer and extract the entire ZIP. On Windows, double-click **Start-TraceForge.bat**. On macOS or Linux, open a terminal in this folder and run `sh start-traceforge.sh`. You can also run `java -jar TraceForge.jar` from this folder.

The launcher opens the dashboard in your browser. If a browser does not open, copy the local address printed in the terminal. Keep the terminal open while using the app. Press Ctrl+C to stop it. Start one instance per database.

## Main menu

Choose **Test Login System** to register a unique ID and password, then sign in using those credentials. List, View and Delete ask for your signed-in user ID. Optionally enter a numeric case ID to show one case. New investigations belong to the signed-in account. Registration and login attempts for known IDs appear in their own Test Login System investigation. Passwords are stored as salted hashes and do not appear in reports. Account sessions expire after eight hours or a server restart.

Cases from versions that did not record an owner stay in the database without an account assignment. No new account automatically receives them.

Choose one action. Use **Main menu** to return.
- **Create investigation** — enter a case name and choose the built-in sample or a UTF-8 log file. Uploads accept up to 1 MiB and 5,000 lines, with each row formatted as `yyyy-MM-dd HH:mm:ss|user|host|action|detail`.
- **List investigations** — see case IDs, names and status.
- **View investigation** — select a case to read its findings and timeline.
- **Delete investigation** — choose a case and confirm removal.
- **Analytics** — choose all your cases or one investigation to see login outcomes, failure rate, activity by date, and flagged actions. Review case opens the saved events for a case with outstanding findings. Refresh reads the latest saved changes.

Cases are saved in `database/traceforge.mv.db`.

## Failed sign-ins and alert review

A fourth failed sign-in for a registered account from the same IP within five minutes triggers a red alert. Open **List investigations** or **View investigation**, enter the account ID and find the existing **Test Login System** case. Its timeline records attempts and source addresses. Related failures are grouped for review. A new qualifying failure can reopen a closed alert. For uploaded logs, the same rule checks each user and host within the case. Legacy records keep their original host information.

To assign the administrator, start the app and copy the one-time setup code printed below the local URL. Sign in to the account you want to use as administrator. Open **Test Login System → Set up administrator**, paste the code and select **Enable administrator**. This assigns one administrator per database. On a restart before setup, use the fresh terminal code.

Open **Test Login System → Review alerts** to see alerts across accounts. Choose **Investigating**, **Resolved** or **False positive** and save. Open and investigating alerts have a red marker. The reviewer and latest change time appear with the alert.

To block an address, select **Block IP** on an alert with an IPv4 address, enter a reason and confirm. The block prevents new TraceForge sign-ins and registrations from the address for 15 minutes. Active sessions continue. Use **Unblock IP** for earlier removal. The app runs locally, so browser sign-ins typically use 127.0.0.1 and a block affects everyone using that address. Imported addresses are taken from log evidence. Blocks are enforced within TraceForge.

## Rebuild with a JDK

The ready-to-run JAR is included. To rebuild after editing the Java or frontend source, run the following from the extracted project folder with JDK 17 or later.

```text
javac --release 17 -encoding UTF-8 -cp lib/h2.jar -sourcepath src -d out src/main/Main.java
jar --create --file TraceForge.jar --manifest manifest.mf -C out . -C . web
```

To run compiled classes directly from an IDE, set its working directory to the extracted TraceForge folder and add `lib/h2.jar` to the classpath. TraceForge loads the frontend from the project's `web` folder when run this way. The packaged JAR carries its own frontend assets.

## Manage security events

Open **View investigation**, select a case, choose **View findings**, then **Manage security events**. Add an event by entering the local event time, account, host or IP address, event type and details. Select **Open** on a stored row to update its review status or delete it. Case findings and analytics use the saved evidence. A case's findings show its recorded incidents and timeline. Login success and failure events store the observed account, host, timestamp and outcome.

## Use MySQL through JDBC

The standard launcher uses the bundled H2 database. To use your own MySQL 8 database, create an empty schema named `traceforge` and use a MySQL account with table creation, reference and data read/write permissions for that schema. Place the MySQL Connector/J driver JAR in `lib` with the exact filename `mysql-connector-j.jar`. The application JAR's manifest includes this path.

From PowerShell in the TraceForge folder, set the connection details and start the same launcher:

```powershell
$env:TRACEFORGE_MYSQL_URL = 'jdbc:mysql://localhost:3306/traceforge'
$env:TRACEFORGE_MYSQL_USER = Read-Host 'MySQL user'
$credential = Get-Credential -UserName $env:TRACEFORGE_MYSQL_USER -Message 'MySQL connection'
$env:TRACEFORGE_MYSQL_PASSWORD = $credential.GetNetworkCredential().Password
.\Start-TraceForge.bat
```

On startup, JDBC creates any missing application tables using `database/schema-mysql.sql`. A new MySQL schema starts empty. To make its first case, choose **Create investigation** and use the sample logs. Existing local cases stay in the H2 database. To use H2 again, launch from a terminal without the three MySQL environment variables.
