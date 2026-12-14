# Postman setup

1. Start the Spring Boot backend from `automation-be`. Its default Postman URL is `https://localhost:8083`.
2. Import both JSON files in this folder and select the **BCRS UAT2 Local** environment. Set local values for `email` and `password`. If the backend uses a different port or certificate, update `baseUrl` and trust the CA or certificate for that local server.
3. Run **Auth → Register** once for a new local account, or **Auth → Login** for an existing account. Successful authentication stores the bearer token in the collection. Keep the token local.
4. Run **Setup checks**. It verifies the action catalog, suite catalog, selected BCRS suite, API Testing catalog, and TREX discovery. These requests read local backend data.
5. Select an individual request under **Runs** only when you intend to start UAT work. Fill in the upstream credentials needed by that suite in your local environment. A successful launch stores `runId` for the status and steps requests.

## Newman

Run from `automation-be` with the backend running. Use a trusted certificate for that instance and an account you intend to use for the check. The **Auth** folder contains both registration and login.

```sh
newman run postman/BCRS-Automation-Hub.postman_collection.json \
  -e postman/BCRS-UAT2-Local.postman_environment.json \
  --env-var "email=${HUB_POSTMAN_EMAIL}" \
  --env-var "password=${HUB_POSTMAN_PASSWORD}" \
  --ssl-extra-ca-certs certs/localhost.pem \
  --folder Auth --folder 'Setup checks' --bail
```

Use **Setup checks** for a read-only check after authenticating. Running the whole collection also starts UAT suites and attempts to cancel the last run.
