precision mediump float;
uniform sampler2D inputImageTexture;
// Android 侧绑定的眼影贴图。
uniform sampler2D eyeshadowTexture;
// 眼影强度滑条控制最终混合权重。
uniform float eyeshadowStrength;
varying vec2 textureCoordinate;

// 每侧眼影边界由 Android 根据 Face Landmarker 关键点构建。
const int EYESHADOW_POINT_COUNT = 14;
uniform vec2 leftEyeshadowPoints[EYESHADOW_POINT_COUNT];
uniform vec2 rightEyeshadowPoints[EYESHADOW_POINT_COUNT];
// 仅在人脸和左右眼影轮廓有效时启用效果。
uniform float eyeshadowReady;
// 眼睑边缘羽化宽度，使用 UV 单位。
float eyeshadowFeatherWidth = 0.02;

// 近似 Rec.709 线性亮度权重，用于亮暗部保护。
vec3 lightRec709 = vec3(0.2126, 0.7152, 0.0722);

float getLightProtection(float luminance){
    // 暗部逐渐放开着色。
    float shadowWeight = smoothstep(0.02, 0.12, luminance);
    // 高光逐渐减少着色，0.5 和 0.8 是本次实验的线性亮度阈值。
    float highlightWeight = 1.0 - smoothstep(0.5, 0.8, luminance);
    // 同时结合区域、素材、用户强度及亮暗部保护。
    return shadowWeight * highlightWeight;
}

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

// 返回眼影区域信息：x 是 0/1 内外标记，y 是到最近边界的 UV 距离。
vec2 getEyeshadowRegionInfo(vec2 uv, vec2 contourPoints[EYESHADOW_POINT_COUNT]){
    float insideMask = 0.0;
    vec2 edgeStart = contourPoints[EYESHADOW_POINT_COUNT - 1];

    float boundaryDistance = 2.0;
    for (int i = 0; EYESHADOW_POINT_COUNT > i; i ++){
        vec2 edgeEnd = contourPoints[i];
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

// 根据上眼睑曲线生成保护权重，眼睑下方不着色。
float getUpperEyelidWeight(vec2 uv, vec2 points[EYESHADOW_POINT_COUNT]) {
    const int UPPER_EYELID_POINT_COUNT = 9;
    vec2 firstPoint = points[0];
    vec2 lastPoint = points[UPPER_EYELID_POINT_COUNT - 1];

    // 超出眼角横向范围时，延续较近眼角的高度，避免额外产生竖直截边。
    float eyelidY = abs(uv.x - firstPoint.x) < abs(uv.x - lastPoint.x) ? firstPoint.y : lastPoint.y;

    // 找到当前横坐标经过的眼睑线段，插值得到该位置的眼睑高度。
    for (int i = 0; i < UPPER_EYELID_POINT_COUNT - 1; i++) {
        vec2 a = points[i];
        vec2 b = points[i + 1];
        if ((a.x > uv.x) != (b.x > uv.x)) {
            // 射线取焦点 根据焦点x的占比取焦点y
            float t = (uv.x - a.x) / (b.x - a.x);
            eyelidY = mix(a.y, b.y, t);
            // eyelidY = a.y + (b.y - a.y) * t;
        }
    }

    // 保留原来的上眼睑保护。
    float eyelidWeight = smoothstep(0.0, eyeshadowFeatherWidth, eyelidY - uv.y);
    // firstPoint 是外眼角，确定当前眼睛朝外的方向。
    float outerDirection = firstPoint.x < lastPoint.x ? -1.0 : 1.0;
    float outerDistance = (uv.x - firstPoint.x) * outerDirection;
    // 外眼角之外逐渐放开；过渡宽度取眼睛横向宽度的 5%，属于效果参数。
    float outerFeatherWidth = max(abs(lastPoint.x - firstPoint.x) * 0.05, 0.0001);
    float outerWeight = smoothstep(0.0, outerFeatherWidth, outerDistance);
    return max(eyelidWeight, outerWeight);
}

vec2 getLocalUV(vec2 uv, vec2 maxValue, vec2 minValue){
    vec2 localUV = (uv - minValue) / (maxValue - minValue);
    return clamp(localUV, 0.0, 1.0);
}

vec3 mixEyeShadow(vec3 sourceRgb, vec2 UV, vec2 points[EYESHADOW_POINT_COUNT], vec2 eyeshadowInfo){
    vec3 mixColor = sourceRgb;

    // 从当前眼影轮廓计算包围盒。
    vec2 boundsMin = points[0];
    vec2 boundsMax = points[0];
    for (int i = 1; i < EYESHADOW_POINT_COUNT; i++) {
        boundsMin = min(boundsMin, points[i]);
        boundsMax = max(boundsMax, points[i]);
    }

    // 按当前包围盒宽度向眼尾延展；20% 是妆容参数，不是 SDK 输出。
    const float OUTER_EXTENSION_RATIO = 0.2;
    float outerPadding = (boundsMax.x - boundsMin.x) * OUTER_EXTENSION_RATIO;
    // 第 0 点是外眼角，第 8 点是内眼角，左右眼分别向自己的外侧扩展。
    if (points[0].x < points[8].x) boundsMin.x -= outerPadding;
    else boundsMax.x += outerPadding;

    vec2 boundsSize = boundsMax - boundsMin;
    // 仅在轮廓有效且包围盒没有退化时转换坐标。
    if (eyeshadowReady > 0.5 && boundsSize.x > 0.0 && boundsSize.y > 0.0) {
        // 当前UV到min的占比等于以总偏移为基底的局部UV坐标。
        vec2 eyeshadowUv = getLocalUV(UV, boundsMax, boundsMin);
        // 用局部坐标读取眼影贴图的颜色和透明度。
        vec4 eyeshadowLayer = texture2D(eyeshadowTexture, eyeshadowUv);
        // 只对上眼睑边界做保护与羽化。
        float eyelidWeight = getUpperEyelidWeight(UV, points);
        // 眼影外侧的淡出交给贴图，不再乘整个闭合多边形的遮罩。
        // 基于输入颜色，计算近似线性亮度。
        vec3 sourceLinear = pow(sourceRgb, vec3(2.2));
        float sourceLuminance = dot(sourceLinear, lightRec709);
        // 光线保护。
        float lightProtection = getLightProtection(sourceLuminance);

        // 在原有权重上，再乘暗部允许程度。
        float eyeshadowAlpha = eyelidWeight * eyeshadowLayer.a * eyeshadowStrength * lightProtection;
        // 最终权重为零时，保留函数开头设置的原色。
        if (eyeshadowAlpha > 0.0) {
            vec3 eyeshadowLinear = pow(eyeshadowLayer.rgb, vec3(2.2));
            vec3 mixedLinear = mix(sourceLinear, eyeshadowLinear, eyeshadowAlpha);
            mixColor = pow(mixedLinear, vec3(1.0 / 2.2));
        }
//        // 权重为零时，直接保留原色，避免无意义的颜色转换。
//        if (eyeshadowAlpha > 0.0) {
//            // 将原图和眼影的 RGB 转换到近似线性空间。
//            vec3 sourceLinear = pow(sourceRgb, vec3(2.2));
//            vec3 eyeshadowLinear = pow(eyeshadowLayer.rgb, vec3(2.2));
//            // 在线性空间中按原来的权重混合。
//            vec3 mixedLinear = mix(sourceLinear, eyeshadowLinear, eyeshadowAlpha);
//            // 将混合结果转换回编码 RGB。
//            mixColor = pow(mixedLinear, vec3(1.0 / 2.2));
//        }
    }
    return mixColor;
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
    //    float featherWeight = smoothstep(0.0, eyeshadowFeatherWidth, min(leftEyeshadowInfo.y, rightEyeshadowInfo.y));

    vec3 leftMixEyeShadow = mixEyeShadow(sourceColor.rgb, uv, leftEyeshadowPoints, leftEyeshadowInfo);
    vec3 resultColor = mixEyeShadow(leftMixEyeShadow, uv, rightEyeshadowPoints, rightEyeshadowInfo);

    // 输出双眼眼影结果，保留原图 alpha。
    gl_FragColor = vec4(resultColor, sourceColor.a);
}
