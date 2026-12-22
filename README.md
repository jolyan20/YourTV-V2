# Signing YorTvNew

The TVs only take an update signed with the key of the app already on them, and that key exists in this repository's
secrets alone. So this branch, which holds nothing else, signs [YorTvNew](https://github.com/jolyan20/YorTvNew):

1. Put the YorTvNew commit to sign in `commit.txt` and push.
2. The run builds that commit without the key, signs both apps in a separate step, and stops unless the certificate is
   the one of 4.32.
3. The signed files are the run's `apks` download; they go to YorTvNew's `apk-latest` release, where the TVs look.

Do not delete this repository or its secrets: without the key no update installs over the app on the TVs.
