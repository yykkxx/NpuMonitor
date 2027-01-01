package com.yykkxx.npumonitor

/**
 * 指标说明表：每个监测量的含义与作用。
 * 用于主界面指标块的说明弹窗与「概览 → 指标说明」卡片。
 */
object MetricDocs {

    data class Item(val key: String, val name: String, val desc: String)

    val items: List<Item> = listOf(
        Item(
            "NPU",
            "NPU 综合利用率",
            "取 HMX 与 HVX 的较大值，表示 NPU 整体忙碌程度；跑本地 AI 推理时升高、空闲时回落。"
        ),
        Item(
            "HMX",
            "HMX 张量核",
            "Hexagon Matrix eXtension 张量核心利用率，负责矩阵乘加等张量运算，是端侧大模型推理的主算力；跑 MobiInfer / Local Dream 等模型时主要看它。"
        ),
        Item(
            "HVX",
            "HVX 向量核",
            "Hexagon Vector eXtension 向量核心利用率，负责向量、图像与信号处理；相机、图像预处理、音频等场景会拉高它。"
        ),
        Item(
            "Q6",
            "Q6 标量负载",
            "DSP 标量核心每秒处理的千周期数（KCPS），反映控制、调度与标量代码的繁忙度；数值越大越忙，通常随推理请求波动。"
        ),
        Item(
            "CDSP",
            "CDSP 频率",
            "CDSP 当前核心频率（MHz）。负载升高时会自动升频，空闲时降到最低频以省电。"
        ),
        Item(
            "HMX_PWR",
            "HMX 电源状态",
            "HMX 张量核的电源门控状态：ON 表示已上电可计算，OFF 表示空闲被关断省电。"
        ),
        Item(
            "HMX_CLK",
            "HMX 时钟",
            "HMX 张量核当前时钟（MHz），与 CDSP 频率一起反映 NPU 算力释放程度。"
        ),
        Item(
            "LPM",
            "LPM 进入次数",
            "CDSP 低功耗模式（Low Power Mode）累计进入次数；持续增长说明子系统在空闲与休眠之间频繁切换。"
        ),
        Item(
            "CPU",
            "CPU 占用",
            "整机与各核心利用率（/proc/stat 两次采样差分）及当前频率，用于判断推理瓶颈是否在 CPU 侧。"
        ),
        Item(
            "GPU",
            "GPU 占用 / 频率",
            "Adreno GPU 利用率与当前频率（kgsl-3d0）；部分推理框架会用 GPU 做前后处理或整图推理。"
        ),
        Item(
            "MEM",
            "内存占用",
            "系统已用内存百分比与 MB 数，加载大模型时明显上升；同时统计监视器自身的内存占用。"
        ),
        Item(
            "TEMP",
            "SoC / 电池温度",
            "热区最高温与电池温度（°C），长时间高负载时用于观察是否触发降频。"
        ),
        Item(
            "SELF",
            "本应用占用",
            "监视器自身 CPU% 与内存 MB（/proc/self/stat 与 status），用于确认监控本身足够轻量。"
        )
    )

    fun find(key: String): Item? = items.firstOrNull { it.key == key }
}
