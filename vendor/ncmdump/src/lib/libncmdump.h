#include "ncmcrypt.h"

#ifdef _WIN32
#define API __declspec(dllexport)
#else
#define API
#endif

extern "C" {
    API NeteaseCrypt* CreateNeteaseCrypt(const char* path);
    API int Dump(NeteaseCrypt* neteaseCrypt, const char* outputPath);
    // deNCM: 解密进度回调（done/total = 已解密/总数据字节；fn 可为空）
    API void SetProgressCallback(NeteaseCrypt* neteaseCrypt,
                                 void (*fn)(void* user, unsigned long long done, unsigned long long total),
                                 void* user);
#ifndef NCMDMP_NO_TAGLIB
    API void FixMetadata(NeteaseCrypt* neteaseCrypt);
#endif
    API void DestroyNeteaseCrypt(NeteaseCrypt* neteaseCrypt);
}