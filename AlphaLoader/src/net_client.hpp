#pragma once
#include <windows.h>
#include <winhttp.h>
#include <string>
#include <vector>
#include <filesystem>
#include <fstream>
#include <sstream>
#include <iomanip>

namespace Net {
    inline std::wstring ToWide(const std::string& s) {
        if (s.empty()) return L"";
        int len = MultiByteToWideChar(CP_UTF8, 0, s.c_str(), -1, nullptr, 0);
        std::wstring ws(len - 1, 0);
        MultiByteToWideChar(CP_UTF8, 0, s.c_str(), -1, ws.data(), len);
        return ws;
    }

    inline std::string UrlEncode(const std::string& s) {
        std::ostringstream out;
        for (unsigned char c : s) {
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '-' || c == '_' || c == '.' || c == '~') {
                out << c;
            } else {
                out << '%' << std::uppercase << std::hex << std::setw(2) << std::setfill('0') << (int)c;
            }
        }
        return out.str();
    }

    struct ParsedUrl {
        bool https = true;
        std::wstring host;
        std::wstring path;
        INTERNET_PORT port = INTERNET_DEFAULT_HTTPS_PORT;
    };

    inline bool CrackUrl(const std::string& url, ParsedUrl& out) {
        std::wstring wurl = ToWide(url);
        URL_COMPONENTS uc{};
        uc.dwStructSize = sizeof(uc);
        wchar_t host[256] = {};
        wchar_t path[2048] = {};
        uc.lpszHostName = host;
        uc.dwHostNameLength = 256;
        uc.lpszUrlPath = path;
        uc.dwUrlPathLength = 2048;

        if (!WinHttpCrackUrl(wurl.c_str(), 0, 0, &uc)) return false;
        out.https = (uc.nScheme == INTERNET_SCHEME_HTTPS);
        out.host = host;
        out.path = path;
        out.port = uc.nPort;
        return true;
    }

    inline std::string HttpGet(const std::string& url) {
        ParsedUrl u;
        if (!CrackUrl(url, u)) return "";

        HINTERNET hSession = WinHttpOpen(L"AlphaLoader/1.0", WINHTTP_ACCESS_TYPE_DEFAULT_PROXY, nullptr, nullptr, 0);
        if (!hSession) return "";
        HINTERNET hConnect = WinHttpConnect(hSession, u.host.c_str(), u.port, 0);
        if (!hConnect) { WinHttpCloseHandle(hSession); return ""; }

        DWORD flags = u.https ? WINHTTP_FLAG_SECURE : 0;
        HINTERNET hReq = WinHttpOpenRequest(hConnect, L"GET", u.path.c_str(), nullptr, nullptr, WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
        std::string result;

        if (hReq) {
            DWORD redir = WINHTTP_OPTION_REDIRECT_POLICY_ALWAYS;
            WinHttpSetOption(hReq, WINHTTP_OPTION_REDIRECT_POLICY, &redir, sizeof(redir));

            if (WinHttpSendRequest(hReq, nullptr, 0, nullptr, 0, 0, 0) && WinHttpReceiveResponse(hReq, nullptr)) {
                DWORD avail = 0;
                while (WinHttpQueryDataAvailable(hReq, &avail) && avail > 0) {
                    std::vector<char> buf(avail);
                    DWORD read = 0;
                    if (WinHttpReadData(hReq, buf.data(), avail, &read) && read > 0) {
                        result.append(buf.data(), read);
                    }
                }
            }
            WinHttpCloseHandle(hReq);
        }

        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return result;
    }

    inline std::string HttpPost(const std::string& url, const std::string& jsonBody) {
        ParsedUrl u;
        if (!CrackUrl(url, u)) return "";

        HINTERNET hSession = WinHttpOpen(L"AlphaLoader/1.0", WINHTTP_ACCESS_TYPE_DEFAULT_PROXY, nullptr, nullptr, 0);
        if (!hSession) return "";
        HINTERNET hConnect = WinHttpConnect(hSession, u.host.c_str(), u.port, 0);
        if (!hConnect) { WinHttpCloseHandle(hSession); return ""; }

        DWORD flags = u.https ? WINHTTP_FLAG_SECURE : 0;
        HINTERNET hReq = WinHttpOpenRequest(hConnect, L"POST", u.path.c_str(), nullptr, nullptr, WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
        std::string result;

        if (hReq) {
            const wchar_t* hdr = L"Content-Type: application/json\r\n";
            if (WinHttpSendRequest(hReq, hdr, -1L, (LPVOID)jsonBody.data(), (DWORD)jsonBody.size(), (DWORD)jsonBody.size(), 0)
                && WinHttpReceiveResponse(hReq, nullptr)) {
                DWORD avail = 0;
                while (WinHttpQueryDataAvailable(hReq, &avail) && avail > 0) {
                    std::vector<char> buf(avail);
                    DWORD read = 0;
                    if (WinHttpReadData(hReq, buf.data(), avail, &read) && read > 0) {
                        result.append(buf.data(), read);
                    }
                }
            }
            WinHttpCloseHandle(hReq);
        }

        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return result;
    }

    inline bool DownloadUsingConnection(HINTERNET hConnect, const std::wstring& wpath, bool https,
                                        const std::filesystem::path& dest, size_t expectedSize = 0, bool force = false) {
        std::error_code ec;
        if (!force && std::filesystem::exists(dest, ec)) {
            auto fsz = std::filesystem::file_size(dest, ec);
            if (!ec && fsz > 0 && (expectedSize == 0 || fsz == expectedSize)) {
                return true;
            }
        }
        std::filesystem::create_directories(dest.parent_path(), ec);
        std::filesystem::path tmp = dest;
        tmp += ".tmp";

        for (int attempt = 0; attempt < 3; attempt++) {
            DWORD flags = https ? WINHTTP_FLAG_SECURE : 0;
            HINTERNET hReq = WinHttpOpenRequest(hConnect, L"GET", wpath.c_str(), nullptr, nullptr, WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
            bool ok = false;

            if (hReq) {
                DWORD redir = WINHTTP_OPTION_REDIRECT_POLICY_ALWAYS;
                WinHttpSetOption(hReq, WINHTTP_OPTION_REDIRECT_POLICY, &redir, sizeof(redir));

                if (WinHttpSendRequest(hReq, nullptr, 0, nullptr, 0, 0, 0) && WinHttpReceiveResponse(hReq, nullptr)) {
                    DWORD statusCode = 0, sz = sizeof(statusCode);
                    WinHttpQueryHeaders(hReq, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER, nullptr, &statusCode, &sz, nullptr);
                    if (statusCode == 200) {
                        size_t written = 0;
                        {
                            std::ofstream out(tmp, std::ios::binary | std::ios::trunc);
                            DWORD avail = 0;
                            while (WinHttpQueryDataAvailable(hReq, &avail) && avail > 0) {
                                std::vector<char> buf(avail);
                                DWORD read = 0;
                                if (WinHttpReadData(hReq, buf.data(), avail, &read) && read > 0) {
                                    out.write(buf.data(), read);
                                    written += read;
                                }
                            }
                            ok = out.good() && written > 0 && (expectedSize == 0 || written == expectedSize);
                        }
                        if (ok) {
                            std::filesystem::remove(dest, ec);
                            std::filesystem::rename(tmp, dest, ec);
                            ok = !ec;
                        }
                    }
                }
                WinHttpCloseHandle(hReq);
            }
            if (ok) return true;
            std::filesystem::remove(tmp, ec);
            Sleep(150);
        }
        return false;
    }

    inline bool DownloadFile(const std::string& url, const std::filesystem::path& dest, size_t expectedSize = 0, bool force = false) {
        std::error_code ec;
        if (!force && std::filesystem::exists(dest, ec)) {
            auto fsz = std::filesystem::file_size(dest, ec);
            if (!ec && fsz > 0 && (expectedSize == 0 || fsz == expectedSize)) {
                return true;
            }
        }

        ParsedUrl u;
        if (!CrackUrl(url, u)) return false;

        HINTERNET hSession = WinHttpOpen(L"AlphaLoader/1.0", WINHTTP_ACCESS_TYPE_DEFAULT_PROXY, nullptr, nullptr, 0);
        if (!hSession) return false;
        HINTERNET hConnect = WinHttpConnect(hSession, u.host.c_str(), u.port, 0);
        if (!hConnect) { WinHttpCloseHandle(hSession); return false; }

        bool ok = DownloadUsingConnection(hConnect, u.path, u.https, dest, expectedSize, force);
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return ok;
    }
}