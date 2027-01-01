set_project("crossdesk")
set_xmakever("3.1.1")
set_license("GPL-3.0-only")

local source_dir = os.getenv("CROSSDESK_SOURCE_DIR") or os.scriptdir()
local desktop_platform = is_plat("windows") or (not is_plat("android") and is_host("windows"))

add_rules("mode.release", "mode.debug")
set_languages("c++17")
set_encodings("utf-8")
if is_plat("windows") then
    -- Shared wire targets and third-party packages must use the same CRT as
    -- the native application.
    set_runtimes("MT")
end
add_requires("nlohmann_json 3.11.3")

option("CROSSDESK_BUILD_DESKTOP")
    set_default(desktop_platform)
    set_showmenu(true)
    set_description("Build the desktop client")
option_end()

local build_desktop = desktop_platform and not is_config("CROSSDESK_BUILD_DESKTOP", false)

if desktop_platform then
    includes(path.join(source_dir, "apps/desktop/xmake/options.lua"))
    setup_options_and_dependencies(build_desktop)
end

if build_desktop then
    includes(path.join(source_dir, "apps/desktop/xmake/platform.lua"))
    includes(path.join(source_dir, "apps/desktop/xmake/rules/slint.lua"))
    includes(path.join(source_dir, "apps/desktop/xmake/rules/about_resources.lua"))
    includes(path.join(source_dir, "apps/desktop/xmake/rules/build_identity.lua"))
    includes(path.join(source_dir, "apps/desktop/xmake/targets.lua"))

    setup_platform_settings()
end

if build_desktop then
    local desktop_src = path.join(source_dir, "apps/desktop/src")
    target("path_manager")
        set_kind("object")
        if is_config("CROSSDESK_PORTABLE", true) then
            add_defines("CROSSDESK_PORTABLE=1")
        end
        add_files(path.join(desktop_src, "path_manager/*.cpp"))
        if is_plat("windows") then
            add_files(path.join(desktop_src, "platform/windows/path_backend.cpp"))
            add_syslinks("Shell32", "Ole32", {public = true})
        end
        add_includedirs(desktop_src, path.join(desktop_src, "path_manager"), {public = true})
    target_end()
end

local wire_dir = path.join(source_dir, "libs/wire")

target("crossdesk_wire")
    set_kind("static")
    add_packages("nlohmann_json", {public = true})
    add_files(path.join(wire_dir, "src/*.cpp"))
    add_headerfiles(path.join(wire_dir,
        "include/(*.h)"))
    add_includedirs(path.join(wire_dir, "include"), {public = true})
target_end()

target("crossdesk_file_browser")
    set_kind("static")
    set_languages("c++20")
    add_deps("crossdesk_wire")
    add_includedirs(path.join(source_dir, "libs/controller/include"), {public = true})
    add_files(path.join(source_dir, "libs/controller/src/file_browser.cpp"))
target_end()

-- CLI source packages omit tests; full checkouts retain these existing targets.
if os.isdir(path.join(wire_dir, "tests")) then
    target("crossdesk_wire_test")
        set_kind("binary")
        set_default(false)
        add_deps("crossdesk_wire")
        add_files(path.join(wire_dir, "tests/wire_test.cpp"))
    target_end()

    target("keyboard_state_wire_test")
        set_kind("binary")
        set_default(false)
        add_deps("crossdesk_wire")
        add_files(path.join(wire_dir,
            "tests/keyboard_state_wire_test.cpp"))
    target_end()
end

if build_desktop then
    includes(path.join(source_dir, "deps/submodules"),
        path.join(source_dir, "deps/thirdparty"))
    setup_targets()
end
