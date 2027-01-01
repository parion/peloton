FROM node:24-bookworm-slim AS node

FROM mcr.microsoft.com/devcontainers/java:17-bookworm

ENV ANDROID_HOME=/opt/android-sdk
ARG CMDLINE_TOOLS=commandlinetools-linux-17093898_latest.zip
ARG CMDLINE_TOOLS_SHA1=004febf4fc1c08a429c3a8bb9811ce5b48c69652

# Building this image accepts the Android SDK licence: https://developer.android.com/studio/terms
# platform-tools (adb) is left out: the scripts deploy from the host. That does not cut the container off from the bike, see README.md.
SHELL ["/bin/bash", "-c"]
RUN set -eux; \
    apt-get update; apt-get install -y --no-install-recommends unzip python3; rm -rf /var/lib/apt/lists/*; \
    curl -fsSL -o /tmp/t.zip "https://dl.google.com/android/repository/${CMDLINE_TOOLS}"; \
    echo "${CMDLINE_TOOLS_SHA1}  /tmp/t.zip" | sha1sum -c -; \
    mkdir -p "$ANDROID_HOME/cmdline-tools"; unzip -q /tmp/t.zip -d "$ANDROID_HOME/cmdline-tools"; \
    mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"; rm /tmp/t.zip; \
    yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null; \
    "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-34" "build-tools;34.0.0" >/dev/null; \
    chmod -R a+rX "$ANDROID_HOME"; chmod a+x "$ANDROID_HOME"/build-tools/34.0.0/{aapt2,zipalign}; \
    test -x "$ANDROID_HOME/build-tools/34.0.0/aapt2"

# Node builds and tests the screens and modules in web/
COPY --from=node /usr/local/bin/node /usr/local/bin/node
COPY --from=node /usr/local/lib/node_modules/npm /usr/local/lib/node_modules/npm
RUN ln -s ../lib/node_modules/npm/bin/npm-cli.js /usr/local/bin/npm; ln -s ../lib/node_modules/npm/bin/npx-cli.js /usr/local/bin/npx; node --version; npm --version

# Chromium for the screen tests. Keep the version the same as playwright-core in web/package.json.
ENV PLAYWRIGHT_BROWSERS_PATH=/opt/ms-playwright
ARG PLAYWRIGHT=1.66.1
RUN set -eux; npx -y "playwright-core@${PLAYWRIGHT}" install --with-deps --only-shell chromium; chmod -R a+rX "$PLAYWRIGHT_BROWSERS_PATH"; rm -rf /var/lib/apt/lists/*; npm cache clean --force

# Robolectric and its Android 10, for the tests in test/android
ENV TEST_LIBS=/opt/test-libs
COPY test-libs.sh test-libs.txt /tmp/libs/
RUN bash /tmp/libs/test-libs.sh; chmod -R a+rX "$TEST_LIBS"; rm -r /tmp/libs

# Coding agents. Sign in inside the container: no account or key from the host is copied in.
ARG CLAUDE_CODE=2.1.358
ARG PASEO=0.23.2
RUN set -eux; npm install -g "@anthropic-ai/claude-code@${CLAUDE_CODE}" "@getpaseo/cli@${PASEO}"; npm cache clean --force; claude --version; paseo --version

# devcontainer.json mounts volumes here. A new volume copies the folder's owner; without this it would belong to root.
RUN install -d -o vscode -g vscode -m 700 /home/vscode/.claude /home/vscode/.paseo
