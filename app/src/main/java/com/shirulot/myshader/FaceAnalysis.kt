package com.shirulot.myshader

import kotlin.math.abs


object FaceAnalysis {

    // MediaPipe 面部轮廓到鼻部中线的语义映射，并非 Mars 索引的一一对应。
    // 保留原来的九组参数布局：左右四层轮廓 + 下巴，Shader 当前仍只使用前八组。
    private val SLIM_FACE_INDEX_PAIRS = arrayOf(
        // 左外侧
        234 to 168,
        // 右外侧
        454 to 168,
        // 左中侧
        132 to 6,
        // 右中侧
        361 to 6,
        // 左内侧
        172 to 197,
        // 右内侧
        397 to 197,
        // 左下颌
        150 to 1,
        // 右下颌
        379 to 1,
        // 下巴
        152 to 1,
    )
    // 沿用画面左/右的命名；对应 MediaPipe 人物自身的右/左眼。
    private val LEFT_EYE_BOUNDARY_INDICES = intArrayOf(33, 7, 163, 144, 145, 153, 154, 155, 133, 173, 157, 158, 159, 160, 161, 246)
    private val RIGHT_EYE_BOUNDARY_INDICES = intArrayOf(263, 249, 390, 373, 374, 380, 381, 382, 362, 398, 384, 385, 386, 387, 388, 466)

    // 每侧 9 个上眼睑点 + 5 个眉毛下沿点；Shader 数组长度需与此一致。
    const val EYESHADOW_POINT_COUNT = 14
    // 依据 MediaPipe FaceLandmarksConnections 与 canonical_face_model 核对分支。
    // 按画面左/右命名：先沿上眼睑从外眼角走到内眼角，再沿眉毛下沿返回。
    // 眉眼之间的连接边由本应用定义，SDK 并未直接提供眼影区域；末点不重复首点。
    private val LEFT_EYESHADOW_BOUNDARY_INDICES = intArrayOf(
        33, 246, 161, 160, 159, 158, 157, 173, 133,
        55, 65, 52, 53, 46,
    )
    private val RIGHT_EYESHADOW_BOUNDARY_INDICES = intArrayOf(
        263, 466, 388, 387, 386, 385, 384, 398, 362,
        285, 295, 282, 283, 276,
    )

    // 根据 MediaPipe 网格位置选择脸颊中心及其相邻点，仍沿用画面左/右命名。
    // 这是用于腮红椭圆的区域定义，不是 SDK 直接输出的标准腮红范围。
    private const val LEFT_BLUSH_CENTER_INDEX = 50
    private const val RIGHT_BLUSH_CENTER_INDEX = 280
    private val LEFT_BLUSH_BOUNDARY_INDICES = intArrayOf(118, 187, 101, 123)
    private val RIGHT_BLUSH_BOUNDARY_INDICES = intArrayOf(347, 411, 330, 352)

    // 外嘴唇轮廓关键点。
    private val LIP_BOUNDARY_INDICES = intArrayOf(61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 409, 270, 269, 267, 0, 37, 39, 40, 185)

    // 内嘴轮廓关键点，后续从外唇权重中扣除口腔区域。
    private val INNER_LIP_BOUNDARY_INDICES = intArrayOf(
        78, 95, 88, 178, 87, 14, 317, 402, 318, 324,
        308, 415, 310, 311, 312, 13, 82, 81, 80, 191,
    )

    /** 按闭合边界顺序打包外唇、内嘴坐标，每两个 Float 对应一个 Shader vec2。 */
    fun calculateLipContours(landmarks: FloatArray): Pair<FloatArray, FloatArray> {
        require(hasValidLandmarks(landmarks)) { "嘴唇关键点数据无效" }
        fun pack(indices: IntArray): FloatArray = FloatArray(indices.size * 2) { offset ->
            landmarks[indices[offset / 2] * 2 + offset % 2]
        }
        return pack(LIP_BOUNDARY_INDICES) to pack(INNER_LIP_BOUNDARY_INDICES)
    }

    /**
     * 计算嘴唇
     */
    fun calculateLipRegion(landmarks: FloatArray): FaceFeatureRegion {
        var minX = 1f
        var maxX = 0f
        var minY = 1f
        var maxY = 0f

        for (index in LIP_BOUNDARY_INDICES) {
            val point = getPoint(landmarks, index)
            minX = minOf(minX, point.x)
            maxX = maxOf(maxX, point.x)
            minY = minOf(minY, point.y)
            maxY = maxOf(maxY, point.y)
        }

        val center = FacePoint((minX + maxX) * 0.5f, (minY + maxY) * 0.5f)
        val radius = FacePoint((maxX - minX) * 0.5f, (maxY - minY) * 0.5f)
        return FaceFeatureRegion(center, radius)
    }

    /** 计算内嘴区域，使用左右嘴角与上下内唇点建立中心，再复用区域半径计算。 */
    fun calculateInnerLipRegion(landmarks: FloatArray): FaceFeatureRegion {
        val left = getPoint(landmarks, 78)
        val right = getPoint(landmarks, 308)
        val top = getPoint(landmarks, 13)
        val bottom = getPoint(landmarks, 14)
        val center = FacePoint((left.x + right.x) * 0.5f, (top.y + bottom.y) * 0.5f)
        return calculateFeatureRegion(landmarks, center, INNER_LIP_BOUNDARY_INDICES)
    }

    private fun calculateFeatureRegion(landmarks: FloatArray, center: FacePoint, boundaryIndices: IntArray): FaceFeatureRegion {
        var radiusX = 0f
        var radiusY = 0f

        for (index in boundaryIndices) {
            val point = getPoint(landmarks, index)
            radiusX = maxOf(radiusX, abs(point.x - center.x))
            radiusY = maxOf(radiusY, abs(point.y - center.y))
        }

        return FaceFeatureRegion(center, FacePoint(radiusX.coerceAtLeast(0.001f), radiusY.coerceAtLeast(0.001f)))
    }

    /**
     * 计算眼睛区域
     */
    fun calculateEyeRegions(landmarks: FloatArray): Pair<FaceFeatureRegion, FaceFeatureRegion> {
        val centers = calculateEyeCenters(landmarks)
        val left = calculateFeatureRegion(landmarks, centers.first, LEFT_EYE_BOUNDARY_INDICES)
        val right = calculateFeatureRegion(landmarks, centers.second, RIGHT_EYE_BOUNDARY_INDICES)
        return left to right
    }

    /** 提取两侧眼影闭合轮廓的原始 UV，不做偏移、扩张或平滑；异常时仅关闭眼影。 */
    fun calculateEyeshadowContours(landmarks: FloatArray): Pair<FloatArray, FloatArray>? {
        if (!hasValidLandmarks(landmarks)) return null
        fun pack(indices: IntArray): FloatArray = FloatArray(indices.size * 2) { offset ->
            landmarks[indices[offset / 2] * 2 + offset % 2]
        }
        val left = pack(LEFT_EYESHADOW_BOUNDARY_INDICES)
        val right = pack(RIGHT_EYESHADOW_BOUNDARY_INDICES)
        if (!hasValidEyeshadowContour(left) || !hasValidEyeshadowContour(right)) return null
        return left to right
    }

    /** CPU 提取和 GL 保存共用校验，拒绝长度错误、非有限/越界坐标和面积退化。 */
    fun hasValidEyeshadowContour(points: FloatArray): Boolean {
        if (points.size != EYESHADOW_POINT_COUNT * 2 || points.any { !it.isFinite() || it !in 0f..1f }) {
            return false
        }
        // 鞋带公式包含末点到首点的闭合边；取绝对值兼容左右两侧相反的绕向。
        var twiceArea = 0.0
        for (index in 0 until EYESHADOW_POINT_COUNT) {
            val next = (index + 1) % EYESHADOW_POINT_COUNT
            twiceArea += points[index * 2].toDouble() * points[next * 2 + 1] -
                points[next * 2].toDouble() * points[index * 2 + 1]
        }
        // 仅作为接近零面积的数值保护，不用于调节眼影大小。
        return abs(twiceArea) > 1e-8
    }

    /** 用检测到的脸颊中心和周围点计算腮红区域，不再依赖人脸框的固定百分比。 */
    fun calculateBlushRegions(landmarks: FloatArray): Pair<FaceFeatureRegion, FaceFeatureRegion> {
        require(hasValidLandmarks(landmarks)) { "脸颊关键点数据无效" }
        // 中心随检测点移动，半径由相邻点的实际 UV 偏移计算，并复用最小半径保护。
        val left = calculateFeatureRegion(landmarks, getPoint(landmarks, LEFT_BLUSH_CENTER_INDEX), LEFT_BLUSH_BOUNDARY_INDICES)
        val right = calculateFeatureRegion(landmarks, getPoint(landmarks, RIGHT_BLUSH_CENTER_INDEX), RIGHT_BLUSH_BOUNDARY_INDICES)
        return left to right
    }

    fun getPoint(landmarks: FloatArray, pointIndex: Int): FacePoint {
        val offset = pointIndex * 2
        require(pointIndex >= 0 && offset + 1 < landmarks.size) { "关键点索引越界：$pointIndex" }
        return FacePoint(landmarks[offset], landmarks[offset + 1])
    }

    fun calculateEyeCenters(landmarks: FloatArray): Pair<FacePoint, FacePoint> {
        // 用眼角中点而非虹膜中心，避免视线变化移动形变中心。
        fun midpoint(first: Int, second: Int): FacePoint {
            val a = getPoint(landmarks, first)
            val b = getPoint(landmarks, second)
            return FacePoint((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
        }
        return midpoint(33, 133) to midpoint(362, 263)
    }

    fun calculateFaceRegion(landmarks: FloatArray): FaceRegion {
        require(landmarks.size >= 2 && landmarks.size % 2 == 0)

        var minX = 1f
        var maxX = 0f
        var minY = 1f
        var maxY = 0f

        for (index in landmarks.indices step 2) {
            minX = minOf(minX, landmarks[index])
            maxX = maxOf(maxX, landmarks[index])
            minY = minOf(minY, landmarks[index + 1])
            maxY = maxOf(maxY, landmarks[index + 1])
        }

        // 用关键点包围盒中心作为脸部区域中心。
        return FaceRegion(
            centerX = (minX + maxX) * 0.5f,
            centerY = (minY + maxY) * 0.5f,
            width = (maxX - minX).coerceAtLeast(0.01f),
            height = (maxY - minY).coerceAtLeast(0.01f),
        )
    }

    private const val REQUIRED_LANDMARK_COUNT = 478

    /** 保留检测到的真实人数，只有恰好一张有效脸才能驱动当前单脸 Shader。 */
    fun singleFaceOrNull(faces: List<FloatArray>): FloatArray? =
        faces.singleOrNull()?.takeIf(::hasValidLandmarks)

    fun hasValidLandmarks(landmarks: FloatArray): Boolean {
        // 当前渲染链只接收完整的一张脸，拒绝多脸拼接数据，避免脸框和五官串用。
        return landmarks.size == REQUIRED_LANDMARK_COUNT * 2 &&
                landmarks.size % 2 == 0 &&
                landmarks.all { it.isFinite() && it in 0f..1f }
    }

    /** 从 SDK 关键点中读取全部瘦脸形变点对。 */
    fun calculateSlimFacePairs(landmarks: FloatArray): List<FaceWarpPair> {
        require(hasValidLandmarks(landmarks)) { "瘦脸关键点数据无效" }

        return SLIM_FACE_INDEX_PAIRS.map { (originIndex, targetIndex) ->
            FaceWarpPair(
                origin = getPoint(landmarks, originIndex),
                target = getPoint(landmarks, targetIndex),
            )
        }
    }
}
