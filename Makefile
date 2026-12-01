.PHONY: help build test lint check run screenshot logs loop release smoke clean

APP_ID    := cx.deco.android
ACTIVITY  := $(APP_ID)/.MainActivity
APK       := app/build/outputs/apk/debug/app-debug.apk
ARTIFACTS := $(CURDIR)/artifacts
SETTLE    ?= 2

help: ## Show this help
	@grep -hE '^[a-z-]+:.*?## ' $(MAKEFILE_LIST) | awk -F':.*?## ' '{printf "  \033[36m%-12s\033[0m %s\n", $$1, $$2}'

build: ## Debug APK
	@./gradlew --quiet assembleDebug

test: ## Unit tests
	@./gradlew --quiet testDebugUnitTest

lint: ## Android lint
	@./gradlew --quiet lintDebug

check: build test lint ## What CI runs

run: build ## Install on the connected device/emulator and relaunch
	@adb install -r $(APK) >/dev/null
	@adb shell am force-stop $(APP_ID)
	@adb shell am start -n $(ACTIVITY) >/dev/null

screenshot: ## Capture the current screen to artifacts/screen.png
	@mkdir -p $(ARTIFACTS)
	@sleep $(SETTLE)
	@adb exec-out screencap -p > $(ARTIFACTS)/screen.png
	@echo "$(ARTIFACTS)/screen.png"

logs: ## Tail this app's logcat (Ctrl-C to stop)
	@adb logcat --pid=$$(adb shell pidof -s $(APP_ID))

loop: run screenshot ## The agent loop: build, launch, capture. Read the PNG afterwards.

release: ## Signed release APK + AAB (needs DECO_KEYSTORE*, see ~/.android-keys/README; else debug-signed)
	@./gradlew --quiet assembleRelease bundleRelease

smoke: release ## Release APK on the emulator: launches, signs-in page opens (scripts/smoke-release.sh)
	@scripts/smoke-release.sh app/build/outputs/apk/release/app-release.apk

clean:
	@./gradlew --quiet clean
	@rm -rf artifacts
