cmake_minimum_required(VERSION 3.20)
project(AlphaLoader LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(FETCHCONTENT_QUIET OFF)

include(FetchContent)

FetchContent_Declare(
    imgui
    URL https://github.com/ocornut/imgui/archive/refs/tags/v1.91.8.zip
    DOWNLOAD_EXTRACT_TIMESTAMP TRUE
)
FetchContent_MakeAvailable(imgui)

set(JSON_HEADER "${CMAKE_CURRENT_BINARY_DIR}/json_inc/nlohmann/json.hpp")
if (NOT EXISTS "${JSON_HEADER}")
    message(STATUS "Downloading single-header nlohmann/json.hpp...")
    file(DOWNLOAD
        "https://github.com/nlohmann/json/releases/download/v3.11.3/json.hpp"
        "${JSON_HEADER}"
        TLS_VERIFY OFF
    )
endif()

set(EXTRA_SOURCES "")
set(RC_CONTENT "")
if (EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/src/app.ico")
    string(APPEND RC_CONTENT "1 ICON \"${CMAKE_CURRENT_SOURCE_DIR}/src/app.ico\"\n")
endif()
if (EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/src/logo.png")
    string(APPEND RC_CONTENT "101 RCDATA \"${CMAKE_CURRENT_SOURCE_DIR}/src/logo.png\"\n")
endif()
if (NOT "${RC_CONTENT}" STREQUAL "")
    file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/app.rc" "${RC_CONTENT}")
    list(APPEND EXTRA_SOURCES "${CMAKE_CURRENT_BINARY_DIR}/app.rc")
endif()

add_executable(AlphaLoader WIN32
    src/main.cpp
    ${EXTRA_SOURCES}
    ${imgui_SOURCE_DIR}/imgui.cpp
    ${imgui_SOURCE_DIR}/imgui_draw.cpp
    ${imgui_SOURCE_DIR}/imgui_tables.cpp
    ${imgui_SOURCE_DIR}/imgui_widgets.cpp
    ${imgui_SOURCE_DIR}/backends/imgui_impl_win32.cpp
    ${imgui_SOURCE_DIR}/backends/imgui_impl_dx11.cpp
)

target_include_directories(AlphaLoader PRIVATE
    src
    "${CMAKE_CURRENT_BINARY_DIR}/json_inc"
    ${imgui_SOURCE_DIR}
    ${imgui_SOURCE_DIR}/backends
)

target_link_libraries(AlphaLoader PRIVATE
    d3d11
    dxgi
    d3dcompiler
    winhttp
    bcrypt
    dwmapi
    shell32
    ole32
    windowscodecs
)

if (MSVC)
    set_property(TARGET AlphaLoader PROPERTY MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")
    target_compile_options(AlphaLoader PRIVATE /utf-8)
    target_compile_definitions(AlphaLoader PRIVATE UNICODE _UNICODE NOMINMAX WIN32_LEAN_AND_MEAN)
endif()