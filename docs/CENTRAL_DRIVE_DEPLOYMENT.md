# Deploying the Rumin Central Drive Broker

The broker deployment is deliberately manual. It is not deployed by pull-request CI and it will not run until the repository's `production` GitHub Environment is configured.

## 1. Google Cloud prerequisites

In the administrator's Google Cloud project:

1. Enable Cloud Run, Cloud Build, Artifact Registry, IAM Credentials, Secret Manager, Firestore, and Google Drive APIs.
2. Create a Firestore Native-mode database.
3. Create the administrator OAuth Web client and authorize the administrator account for `https://www.googleapis.com/auth/drive.file` with offline access.
4. Create the `Rumin AI Central Memory` folder in the administrator's My Drive using that same OAuth client; record its folder ID.
5. Create three Secret Manager secrets with these exact names and add the values as secret versions:
   - `RUMIN_ADMIN_OAUTH_CLIENT_ID`
   - `RUMIN_ADMIN_OAUTH_CLIENT_SECRET`
   - `RUMIN_ADMIN_DRIVE_REFRESH_TOKEN`
6. Create a dedicated Cloud Run runtime service account. Grant it Firestore access (for example, `roles/datastore.user`) and `roles/secretmanager.secretAccessor` on the three secrets. The Drive OAuth refresh token is the identity used to access the administrator's Drive; the runtime service account does not replace it.
7. Configure Workload Identity Federation for this GitHub repository. Restrict the provider attribute condition to this repository and the intended deployment branch/environment. Grant the GitHub deploy service account `roles/run.admin`, `roles/cloudbuild.builds.editor`, `roles/artifactregistry.writer`, `roles/iam.serviceAccountUser` on the runtime service account, and permission to deploy with the configured secrets. Do not create a downloadable service-account key.

## 2. GitHub Environment configuration

Create a GitHub Environment named `production` and add these **environment variables**:

| Variable | Value |
|---|---|
| `GCP_PROJECT_ID` | Google Cloud project ID |
| `GCP_REGION` | Cloud Run region, e.g. `asia-south1` |
| `GCP_WIF_PROVIDER` | Full Workload Identity Provider resource name |
| `GCP_DEPLOY_SERVICE_ACCOUNT` | Email of the GitHub deployment service account |
| `GCP_RUNTIME_SERVICE_ACCOUNT` | Email of the Cloud Run runtime service account |
| `RUMIN_DRIVE_ROOT_FOLDER_ID` | ID of the administrator-owned Drive root folder |

No OAuth refresh token or client secret should be placed in GitHub variables, repository files, or the Android app. Those values belong only in Secret Manager.

## 3. Deploy

After the Google Cloud and GitHub environment setup is complete, open **Actions → Deploy Rumin Central Drive Broker → Run workflow** and run it against the approved deployment branch.

The workflow uses GitHub OIDC / Workload Identity Federation and deploys the broker to Cloud Run. The service is publicly reachable because Android cannot use a Cloud Run service-account credential; all memory/device routes still require the broker's application-level bearer token. Keep that check enabled and configure quotas/monitoring before production use.

## 4. Configure Android builds

After Cloud Run reports a successful deployment, copy the HTTPS service URL and add it as the GitHub Actions variable or secret `RUMIN_CENTRAL_BROKER_URL` used by the Android build. Rebuild the Android app and verify enrollment, encrypted upload, restore, and device revocation with a test Google account before production release.

## 5. What CI does not prove

Pull-request CI checks source syntax, tests, and Android compilation. It does not prove that Google OAuth consent, Secret Manager permissions, Cloud Run deployment, Drive file access, or real-device background sync work. Those require the deployment and integration tests above.
