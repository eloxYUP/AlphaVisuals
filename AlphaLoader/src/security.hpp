#pragma once
#include <windows.h>
#include <bcrypt.h>
#include <string>
#include <sstream>
#include <iomanip>
#include <vector>

namespace Security {
    inline bool IsDebuggerDetected() {
        if (IsDebuggerPresent()) return true;
        BOOL remote = FALSE;
        CheckRemoteDebuggerPresent(GetCurrentProcess(), &remote);
        return remote == TRUE;
    }

    inline std::string Sha256Hex(const std::string& input) {
        BCRYPT_ALG_HANDLE hAlg = nullptr;
        BCRYPT_HASH_HANDLE hHash = nullptr;
        std::string out;

        if (BCryptOpenAlgorithmProvider(&hAlg, BCRYPT_SHA256_ALGORITHM, nullptr, 0) == 0) {
            DWORD hashLen = 0, dataLen = 0;
            BCryptGetProperty(hAlg, BCRYPT_HASH_LENGTH, (PUCHAR)&hashLen, sizeof(DWORD), &dataLen, 0);
            std::vector<BYTE> hash(hashLen);

            if (BCryptCreateHash(hAlg, &hHash, nullptr, 0, nullptr, 0, 0) == 0) {
                BCryptHashData(hHash, (PUCHAR)input.data(), (ULONG)input.size(), 0);
                BCryptFinishHash(hHash, hash.data(), hashLen, 0);

                std::ostringstream ss;
                for (BYTE b : hash) {
                    ss << std::hex << std::setw(2) << std::setfill('0') << (int)b;
                }
                out = ss.str();
                BCryptDestroyHash(hHash);
            }
            BCryptCloseAlgorithmProvider(hAlg, 0);
        }
        return out;
    }

    inline std::string GetHWID() {
        std::string raw = "AV_";

        HKEY hKey;
        if (RegOpenKeyExA(HKEY_LOCAL_MACHINE, "SOFTWARE\\Microsoft\\Cryptography", 0, KEY_READ | KEY_WOW64_64KEY, &hKey) == ERROR_SUCCESS) {
            char buf[128] = {};
            DWORD sz = sizeof(buf);
            if (RegQueryValueExA(hKey, "MachineGuid", nullptr, nullptr, (LPBYTE)buf, &sz) == ERROR_SUCCESS) {
                raw += buf;
            }
            RegCloseKey(hKey);
        }

        DWORD serial = 0;
        GetVolumeInformationA("C:\\", nullptr, 0, &serial, nullptr, nullptr, nullptr, 0);
        raw += "_" + std::to_string(serial);

        return Sha256Hex(raw);
    }
}