precision mediump float;
uniform sampler2D inputImageTexture;
uniform float eyeshadowStrength;
varying vec2 textureCoordinate;

// 左右轮廓各由 Android 根据 Face Landmarker 关键点构建 14 个 UV 点。
const int EYESHADOW_POINT_COUNT = 14;
uniform vec2 leftEyeshadowPoints[EYESHADOW_POINT_COUNT];
uniform vec2 rightEyeshadowPoints[EYESHADOW_POINT_COUNT];
// 仅在人脸和左右眼影轮廓均有效时启用遮罩。
uniform float eyeshadowReady;

// 眼影从轮廓边界向内渐强，羽化宽度使用 UV 单位。
float eyeshadowFeatherWidth = 0.02;

// 计算当前点到一条眼影边界线段的最短距离，结果使用 UV 单位。
float getEyeshadowEdgeDistance(vec2 edgeStart, vec2 edgeEnd, vec2 point){
    // 两个向量都指向线段起点，保持投影计算的方向一致。
    vec2 endToStart = edgeStart - edgeEnd;
    vec2 pointToStart = edgeStart - point;
    // 计算线段长度的平方。
    float edgeLengthSquared = dot(endToStart, endToStart);
    // 端点重合时，线段退化成一个点，直接返回到起点的距离。
    if (edgeLengthSquared <= 0.0) return length(pointToStart);
    // 使用真实长度平方计算投影比例。
    float projectionRatio = dot(endToStart, pointToStart) / edgeLengthSquared;
    float segmentRatio = clamp(projectionRatio, 0.0, 1.0);
    // 从起点沿终点方向前进，得到线段上离当前点最近的位置。
    vec2 closestPoint = edgeStart - segmentRatio * endToStart;
    // 返回当前点到最近位置的距离。
    return length(point - closestPoint);
}

// 返回轮廓信息：x 是 0/1 内外标记，y 是到最近边界的 UV 距离。
vec2 getEyeshadowRegionInfo(vec2 uv, vec2 contourPoints[EYESHADOW_POINT_COUNT]){
    float insideMask = 0.0;
    // 从末点开始遍历，确保最后一条边会闭合到第一个点。
    vec2 edgeStart = contourPoints[EYESHADOW_POINT_COUNT - 1];
    float boundaryDistance = 2.0;
    for (int i = 0; EYESHADOW_POINT_COUNT > i; i ++){
        vec2 edgeEnd = contourPoints[i];
        // 逐边更新最近距离，最终得到到整个轮廓边界的最短距离。
        float edgeDistance = getEyeshadowEdgeDistance(edgeStart, edgeEnd, uv);
        boundaryDistance = min(boundaryDistance, edgeDistance);
        // 两个端点位于当前水平线的不同侧时，计算与这条边的交点。
        if ((edgeStart.y > uv.y) != (edgeEnd.y > uv.y)){
            float intersectionRatio = (uv.y - edgeStart.y) / (edgeEnd.y - edgeStart.y);
            // 横坐标也前进同样的百分比。
            float intersectionX = edgeStart.x + intersectionRatio * (edgeEnd.x - edgeStart.x);
            // 交点位于像素右侧时，切换一次内外状态。
            if (uv.x < intersectionX) {
                insideMask = 1.0 - insideMask;
            }
        }
        edgeStart = edgeEnd;
    }
    return vec2(insideMask, boundaryDistance);
}

void main() {
    // 取得当前片元对应的归一化纹理坐标，后续区域判断和取样共用它。
    vec2 uv = textureCoordinate;
    // 读取原图 alpha，保持 inputImageTexture 处于实际使用状态。
    vec4 sourceColor = texture2D(inputImageTexture, uv);

    // 分别计算左右眼影轮廓：x 表示是否在轮廓内，y 表示到轮廓边界的距离。
    vec2 leftEyeshadowInfo = getEyeshadowRegionInfo(uv, leftEyeshadowPoints);
    vec2 rightEyeshadowInfo = getEyeshadowRegionInfo(uv, rightEyeshadowPoints);

    // 合并左右眼内部区域；eyeshadowReady 无效时将两侧遮罩一并关闭。
    float eyeshadowMask = max(leftEyeshadowInfo.x, rightEyeshadowInfo.x) * eyeshadowReady;

    // 将最近边界距离转换为羽化权重，过渡宽度由 eyeshadowFeatherWidth 控制。
    float featherWeight = smoothstep(0.0, eyeshadowFeatherWidth, min(leftEyeshadowInfo.y, rightEyeshadowInfo.y));

    // 将原图颜色与自身相乘，得到眼影的目标颜色。
    vec3 eyeshadowTargetColor = sourceColor.rgb * sourceColor.rgb;
    // 将眼影颜色和区域覆盖程度组合成一个 RGBA 妆容层。
    vec4 eyeshadowLayer = vec4(eyeshadowTargetColor, featherWeight * eyeshadowMask);
    // 妆容层的覆盖程度乘整体强度，得到最终混合使用的透明度。
    float eyeshadowAlpha = eyeshadowLayer.a * eyeshadowStrength;

    // 根据眼影透明度将目标颜色混入原图。
    vec3 resultColor = mix(sourceColor.rgb, eyeshadowLayer.rgb, eyeshadowAlpha);
    // 输出混合后的 RGB，同时沿用原图 alpha。
    gl_FragColor = vec4(resultColor, sourceColor.a);
}
