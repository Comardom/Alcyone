package com.comardom.alcyone.data

// Persist stable keys, independent of the symbol or its translated label.
internal enum class ScheduleIcon(val key: String, val label: String) {
    Birthday("birthday", "生日"),
    Trip("trip", "旅行"),
    Meal("meal", "用餐"),
    Shopping("shopping", "购物"),
    Gift("gift", "礼物"),
    Medicine("medicine", "服药"),
    Study("study", "阅读"),
    Run("run", "跑步"),
    Injection("injection", "打针"),
    Milk("milk", "喂奶"),
    Pet("pet", "宠物"),
    Pad("pad", "卫生巾"),
    Meeting("meeting", "会议"),
    Exam("exam", "考试"),
    Train("train", "乘车"),
    Flight("flight", "航班"),
    Coffee("coffee", "咖啡"),
    Movie("movie", "电影"),
    Music("music", "音乐"),
    Laundry("laundry", "洗衣"),
    Package("package", "取件"),
    Payment("payment", "缴费"),
    Sleep("sleep", "休息"),
    Appointment("appointment", "就诊");

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key }
    }
}
