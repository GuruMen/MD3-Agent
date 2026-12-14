# MD3 Agent fork
- Keep upstream changes separate from feat/chatgpt-auth. Do not merge main without owner review.
- The probe is debug-only. Keep credentials, device codes and chats out of logs and commits.
- Do not read .env, .env.*, *.pem or secrets directories.
- Run python poc/check.py and ./gradlew :app:assembleDebug before delivery.
- Report transport, account login and phone response as separate checks.
