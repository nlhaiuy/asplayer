package com.nlhaiuy.asplayer.update;

import android.os.ParcelFileDescriptor;

interface IInstaller {
    // 16777114 是 Shizuku 约定的销毁方法编号
    void destroy() = 16777114;
    String install(in ParcelFileDescriptor apk, long size) = 1;
    // 返回未能授予的项目名称，全部成功时为空
    String grantPermissions(int userId) = 2;
}
