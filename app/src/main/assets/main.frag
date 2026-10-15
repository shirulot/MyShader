precision mediump float;
uniform sampler2D inputImageTexture;
uniform float whitenStrength;
// 接收 Android 侧绑定的眼影贴图。
uniform sampler2D eyeshadowTexture;
// 黑眼圈滑条控制下眼区域的提亮幅度。
uniform float blackCircleStrength;
// 大眼滑条控制眼睛区域的放大强度，范围由 Android SeekBar 限制为 0.00--0.15，步长为 0.005。
uniform float bigEyeStrength;
// 瘦脸滑条控制轮廓向内部收缩的强度，范围为 0.00--0.05，步长为 0.005。
uniform float slimFaceStrength;
// 口红滑条控制目标色混入原图的强度，范围由 Android 端限制为 0.00--0.50。
uniform float lipstickStrength;
// 独立腮红滑条控制混色强度，范围为 0.00--0.30。
uniform float blushStrength;
// 独立范围滑条控制满权重区域的大小，数值越大着色区域越大。
uniform float blushRange;
varying vec2 textureCoordinate;

// SDK 眼部轮廓计算出的原始半径。
uniform vec2 leftEyeRadius;
uniform vec2 rightEyeRadius;
// SDK 检测得到的左右眼中心。
uniform vec2 leftEyeCenter;
uniform vec2 rightEyeCenter;

// 按当前包围盒宽度向眼尾延展；20% 是妆容参数，不是 SDK 输出。
const float OUTER_EXTENSION_RATIO = 0.2;
// 每侧眼影点数，与 Android FaceAnalysis.EYESHADOW_POINT_COUNT 保持一致。
const int EYESHADOW_POINT_COUNT = 14;
// Android 上传的左右眼影边界，按闭合顺序排列原始 UV 点。
uniform vec2 leftEyeshadowPoints[EYESHADOW_POINT_COUNT];
uniform vec2 rightEyeshadowPoints[EYESHADOW_POINT_COUNT];
// 当前单脸和两侧眼影轮廓有效时为 1，否则为 0。
uniform float eyeshadowReady;
// 独立眼影滑条控制混色强度，范围 0.00--1.00，默认 1.00。
uniform float eyeshadowStrength;

// SDK 轮廓起点及其对应的脸部内部目标点。
uniform vec2 slimOrigins[9];
uniform vec2 slimTargets[9];

//取亮度 RC709
vec3 lightRec709 = vec3(0.2126, 0.7152, 0.0722);

// SDK 内嘴轮廓计算出的中心和半径。
uniform vec2 innerLipCenter;
uniform vec2 innerLipRadius;
// 外部分析得到的人脸框中心。
uniform vec2 faceCenter;
// 外部分析得到的人脸框宽高。
uniform vec2 faceSize;
// 标记当前人脸框数据是否可用。
uniform float faceCenterReady;


// 有效高光带
float HIGHTLIGHT_START = 0.65;
float HIGHTLIGHT_END = 0.9;
// 有效阴影带
float SHADOW_START = 0.1;
float SHADOW_END = 0.3;

// hue 肤色色相判断
float SKIN_HUE_START = 0.08;
float SKIN_HUE_END = 0.14;

// Saturation 肤色饱和度判断
float SKIN_SATURATION_START = 0.08;
float SKIN_SATURATION_END = 0.20;

float eyeXRatio = 2.0;
float eyeYRatio = 4.5;
// SDK 外唇轮廓计算出的中心和半径。
uniform vec2 lipCenter;
uniform vec2 lipRadius;

const int LIP_POINT_COUNT = 40;
// 沿外唇边界依次排列的 20 个关键点。
uniform vec2 smoothOuterLipPoints[LIP_POINT_COUNT];
uniform vec2 smoothInnerLipPoints[LIP_POINT_COUNT];

// 选择一个固定的口红目标色。
vec3 lipstickColor = vec3(0.78, 0.06, 0.16);

// 从边界向嘴唇内部逐渐增强，宽度暂用 UV 单位。
float featherWidth = 0.001;
// 从边界向眼影内部逐渐增强，羽化宽度使用 UV 单位。
float eyeshadowFeatherWidth = 0.02;
// Android 根据 SDK 关键点计算的画面左侧腮红区域。
uniform vec2 leftBlushCenter;
uniform vec2 leftBlushRadius;
uniform vec2 rightBlushCenter;
uniform vec2 rightBlushRadius;

float getHue(vec3 color);
float getSaturation(vec3 color);

float getFaceBoxWeight(){
    // 计算人脸框的左右、上下边界。
    vec2 faceMin = faceCenter - faceSize * 0.5;
    vec2 faceMax = faceCenter + faceSize * 0.5;

    // 当前片元同时位于四条边界内时，人脸框权重为 1。
    float faceBoxWeight =
    step(faceMin.x, textureCoordinate.x) *
    step(textureCoordinate.x, faceMax.x) *
    step(faceMin.y, textureCoordinate.y) *
    step(textureCoordinate.y, faceMax.y) *
    faceCenterReady;
    return faceBoxWeight;
}

float getZoneWeight(vec2 center, vec2 radius){
    // textureCoordinate - eyeCenter 求出坐标的xy差 也就是当前片元距离眼睛中心点的偏移量
    // / radius 归一化 /当前倍率之后得出 用length计算距离 最小的为0黑色 眼中心点 逐渐变大 最后到1.0 这部分都是黑色渐变 大于等于1部分最终现实为白色
    vec2 offset = (textureCoordinate - center) / radius;
    // 获取长度
    float zoneDistance = length(offset);
    // 将眼周距离转换为带羽化边缘的遮罩。
    return 1.0 - smoothstep(0.75, 1.0, zoneDistance);
}

// 获取皮肤颜色权重
float getSkinCandidateWeight(vec3 color) {
    float hue = getHue(color);
    float saturation = getSaturation(color);
    float value = max(max(color.r, color.g), color.b);

    // 限制肤色色相范围。
    float hueWeight = 1.0 - smoothstep(SKIN_HUE_START, SKIN_HUE_END, hue);
    // 排除饱和度过低的灰、白、黑区域。
    float saturationWeight = smoothstep(SKIN_SATURATION_START, SKIN_SATURATION_END, saturation);
    // 保护过暗阴影和过亮高光。
    float shadowWeight = smoothstep(SHADOW_START, SHADOW_END, value);
    float highlightWeight = 1.0 - smoothstep(HIGHTLIGHT_START, HIGHTLIGHT_END, value);

    return hueWeight * saturationWeight * shadowWeight * highlightWeight;
}

// 获取大眼
vec2 getBigEyeUv(vec2 uv, vec2 radius, vec2 center){
    // 使用 SDK 左眼中心和轮廓半径建立椭圆形影响区域。
    vec2 eyeOffset = uv - center;
    vec2 effectRadius = max(radius * 2.0, vec2(0.001));
    float eyeDistance = length(eyeOffset / effectRadius);
    float eyeWeight = (1.0 - smoothstep(0.0, 1.0, eyeDistance)) * faceCenterReady;
    float safeBigEyeStrength = clamp(bigEyeStrength, 0.0, 0.15);
    // 让采样位置向眼睛中心收缩，使眼睛内容向外放大。
    float eyeScale = 1.0 - safeBigEyeStrength * eyeWeight;
    return center + eyeOffset * eyeScale;
}

// 根据真实轮廓起点和目标点计算局部瘦脸采样坐标。
vec2 getSlimFaceUv(vec2 uv, vec2 origin, vec2 target) {
    vec2 direction = target - origin;
    // 暂用两点间的 UV 距离作为影响半径，并避免零半径。
    float radius = max(length(direction), 0.001);
    float weight = 1.0 - smoothstep(0.0, radius, length(uv - origin));
    float safeSlimFaceStrength = clamp(slimFaceStrength, 0.0, 0.05);
    // 沿目标方向的反方向采样，使轮廓内容向目标方向收缩。
    return uv - direction * safeSlimFaceStrength * weight * faceCenterReady;
}

// 检查是否溢出UV 溢出 0 不溢出 1
float insideUv(vec2 value){
    return step(0.0, value.x) * step(value.x, 1.0) * step(0.0, value.y) * step(value.y, 1.0);
}
// 提前声明后面的距离函数，供轮廓函数调用。
float getSegmentDistance(vec2 p, vec2 a, vec2 b);

// 当前UV坐标向单一方向延长后看会和边界的两点相邻的支线相交多少次 如果奇数次则代表在内 否则在外
vec2 getPolygonInfo(vec2 uv, vec2 lipPoints[LIP_POINT_COUNT]) {
    // 从当前像素向右发射射线，每穿过一次边界就切换内外状态。
    float inside = 0.0;
    // UV 范围内的距离小于 2，先用较大值初始化。
    float minDistance = 2.0;
    // 从最后一个点开始，让第一条边连接最后一点与第一点。
    vec2 a = lipPoints[LIP_POINT_COUNT - 1];
    for (int i = 0; i < LIP_POINT_COUNT; i++) {
        vec2 b = lipPoints[i];
        // 每条边都计算距离，保留最小值。
        float edgeDistance = getSegmentDistance(uv, a, b);
        minDistance = min(minDistance, edgeDistance);
        // 只有边的两端跨过当前高度，才可能与射线相交。
        if ((a.y > uv.y) != (b.y > uv.y)) {
            // 求这条边在当前高度上的横坐标；此分支内两端高度不同。
            // 当前高度位于 A 到 B 的百分之几。
            float t = (uv.y - a.y) / (b.y - a.y);
            // 横坐标也前进同样的百分比。
            float crossX = a.x + t * (b.x - a.x);
            // 交点位于像素右侧时，切换一次内外状态。
            if (uv.x < crossX) {
                inside = 1.0 - inside;
            }
        }
        // 下一条边从当前点出发。
        a = b;
    }
    return vec2(inside, minDistance);
}

// 计算点 p (UV) 到线段 AB 的最短距离。
// 找寻可以垂直的线段上 得到对应的权重
float getSegmentDistance(vec2 p, vec2 a, vec2 b) {
    // 以a为原点b的坐标(b对a偏移)
    vec2 ab = b - a;
    // 以a为原点p的坐标(p对a偏移)
    vec2 ap = p - a;
    // 重要: 推导过程
    //    // 如果ab存在倾斜算出斜边长 推导斜边
    //    float abLength = length(ab);
    //    // 归一化得出每个单位对应多少x y。AB 的单位方向：沿 AB 每走 1 个单位，x/y 各走多少
    //    vec2 abNormalize = normalize(ab);
    //    // AP 在 AB 单位方向上的长度，也就是 AQ
    //    float aq = ap.x * abNormalize.x + ap.y * abNormalize.y;
    //    // AQ 占整条 AB 的比例
    //    float t = aq / max(abLength, 0.00000001);
    // 投影得到最近位置的进度，并避免两个端点重合时除以零。
    // 计算线段长度的平方。
    float abLengthSquared = dot(ab, ab);
    // 长度平方为零时按一个点处理，避免除零。
    if (abLengthSquared <= 0.0) return length(ap);
    // 使用原始平方长度计算投影比例。
    float t = dot(ap, ab) / abLengthSquared;
    // 将位置限制在线段内部，避免落到延长线上。
    t = clamp(t, 0.0, 1.0);
    // 得到线段上最近的点Q = 垂足坐标
    vec2 q = a + t * ab;
    // 计算距离。
    return length(p - q);
}

float getBlushWeight(vec2 uv, vec2 center, vec2 radius){
    radius = max(radius, vec2(0.001));
    // 计算归一化的椭圆距离。当前uv坐标距离圆心有几个半径的距离 如果大于半径则会大于1 所以这里最后要取反
    float blushDistance = length((uv - center) / radius);
    // 满权重区域范围限制在 0.40 到 1.00，保留关键点计算出的外边界。
    float safeBlushRange = clamp(blushRange, 0.4, 1.0);
    // 最大范围时覆盖完整椭圆，避免 smoothstep 的两个边界相等。
    if (safeBlushRange >= 1.0) {
        return (1.0 - step(1.0, blushDistance)) * faceCenterReady;
    }
    // 数值越大，淡出起点越靠外，明显着色区域随之扩大。
    float fadeStart = safeBlushRange;
    float blushWeight = (1.0 - smoothstep(fadeStart, 1.0, blushDistance)) * faceCenterReady;
    return blushWeight;
}

float getLightProtection(float luminance){
    // 暗部逐渐放开着色。
    float shadowWeight = smoothstep(0.02, 0.12, luminance);
    // 高光逐渐减少着色，0.5 和 0.8 是本次实验的线性亮度阈值。
    float highlightWeight = 1.0 - smoothstep(0.5, 0.8, luminance);
    // 同时结合区域、素材、用户强度及亮暗部保护。
    return shadowWeight * highlightWeight;
}

float getEyeWeight(vec2 UV, vec2 center, vec2 radius){
    float lenghtWeight = length((UV - center) / max(radius, 0.0001));
    return (1.0 - step(1.0, lenghtWeight)) * faceCenterReady;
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

vec2 getLocalUV(vec2 uv,vec2 max,vec2 min){
    vec2 localUV = (uv - min) / (max - min);
    return clamp(localUV,0.0,1.0);
}

vec3 mixEyeShadow(vec3 sourceRgb, vec2 UV, vec2 points[EYESHADOW_POINT_COUNT], vec2 eyeshadowInfo){
    vec3 mixColor = sourceRgb;

    // 从左眼影轮廓计算包围盒。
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
        // 当前UV到min的便宜占总偏移的比 也等于以当前总偏移为基底 当前的UV坐标 = 局部坐标
        vec2 eyeshadowUv = getLocalUV(UV,boundsMax,boundsMin);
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
    }
    return mixColor;
}

void main() {
    // 取得当前片元对应的归一化纹理坐标，后续区域判断和取样共用它。
    vec2 uv = textureCoordinate;
    // 读取原图 alpha，保持 inputImageTexture 处于实际使用状态。
    vec4 sourceColor = texture2D(inputImageTexture, uv);
}

// 详细查看 [res/drawable/hue_color_ring.png]
// 将 RGB 转换为 0--1 范围的 HSV 色相 H。
float getHue(vec3 color) {
    // 取到通道最大值
    float maxValue = max(max(color.r, color.g), color.b);
    // 取到通道最小值
    float minValue = min(min(color.r, color.g), color.b);
    // 三通道最大差 同时也是value
    float delta = maxValue - minValue;
    //最大值与最小值几乎相等时属于无彩色,H 没有定义，这里安全返回 0。是灰/白/黑 三色
    if (delta < 0.0001) return 0.0;
    // 如果最大为红 则去计算他是偏向正负 正则为色环右方的黄色 负则为左边的品红 这里的mod单纯用来校正负值 后续不需要因为后续不是从0开始
    if (maxValue == color.r) return mod((color.g - color.b) / delta, 6.0) / 6.0;
    // 如果最大为绿 则去计算他是偏向正负 正则为色环右方的青色 负则为左边的黄色 +2是因为移动到绿区块
    if (maxValue == color.g) return ((color.b - color.r) / delta + 2.0) / 6.0;
    // 如果最大为蓝 则去计算他是偏向正负 正则为色环右方的品红 负则为左边的青色 +4是因为移动到蓝区块
    return ((color.r - color.g) / delta + 4.0) / 6.0;
}
// 饱和度
float getSaturation(vec3 color){
    float maxChannel = max(max(color.r, color.g), color.b);
    float minChannel = min(min(color.r, color.g), color.b);
    return (maxChannel - minChannel) / max(maxChannel, 0.0001);
}
