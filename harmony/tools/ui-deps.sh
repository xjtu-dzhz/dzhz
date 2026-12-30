# Sourced from the repository root.
# Use the OHOS port of the upstream UI submodule, including its window privacy fixes.
pinned_checkout() {
    local name=$1 rev=$2 path=$3
    if [[ ! -d "$path/.git" ]]; then
        git init -q "$path"
        git -C "$path" fetch --depth=1 --no-tags "https://github.com/xjtu-dzhz/$name.git" "$rev"
        git -C "$path" checkout -q --detach "$rev"
    fi
    test "$(git -C "$path" rev-parse HEAD)" = "$rev"
    git -C "$path" diff --exit-code HEAD
}
prepare_ui() {
    local rev=c152a011c3e01a987bfbf4762cd06b206f947bf9
    local sub=thirdparty/compose-dzhz-ui
    if [[ -d "$sub/ui/src/commonMain/kotlin" ]] &&
        [[ "$(git -C "$sub" rev-parse HEAD 2>/dev/null)" == "$rev" ]] &&
        git -C "$sub" diff --exit-code HEAD >/dev/null 2>&1; then
        return 0
    fi
    pinned_checkout compose-dzhz-ui "$rev" harmony/.deps/dzhz-ui
}

prepare_colors() {
    local repo="$PWD/harmony/.deps/team-maven"
    pinned_checkout material-color-utilities-ohos 3a8f0a7fe34d6e9ad4ec01e2b5ec63d7f3eadb6d harmony/.deps/material-color
    (
        cd harmony/.deps/material-color/harmony
        bash ./gradlew --no-daemon --max-workers=2 "-Pkotlin.native.home=$CPF_KOTLIN_NATIVE_HOME" \
            "-Dmaven.repo.local=$repo" :material-color-utilities:publishToMavenLocal
    )
    pinned_checkout miuix-ohos 92c24e224920736d0bb9805f5eb9396f57c92dc0 harmony/.deps/miuix-ohos
    (
        cd harmony/.deps/miuix-ohos/harmony
        bash ./gradlew --no-daemon --max-workers=2 "-Pkotlin.native.home=$CPF_KOTLIN_NATIVE_HOME" \
            "-Dmaven.repo.local=$repo" \
            :miuix-core:publishToMavenLocal :miuix-material:publishToMavenLocal \
            :miuix-squircle:publishToMavenLocal :miuix-nav:publishToMavenLocal
    )
}
