precision mediump float;
uniform sampler2D inputImageTexture;
varying vec2 textureCoordinate;

// Android 根据 SDK 关键点计算左右眼中心和轮廓半径。
uniform vec2 leftEyeRadius;
uniform vec2 rightEyeRadius;
uniform vec2 leftEyeCenter;
uniform vec2 rightEyeCenter;
// 标记当前人脸区域数据是否可用；无有效人脸时关闭遮罩。
uniform float faceCenterReady;

// 当前遮罩不依赖腮红强度滑条，权重只由眼部椭圆和人脸有效状态决定。
// 椭圆边界直接使用 SDK 半径，不使用范围滑条或边缘渐变。
float getEyeWeight(vec2 UV, vec2 center, vec2 radius){
    // 将偏移按椭圆半径归一化，距离小于 1 表示当前片元位于眼部区域内。
    float lenghtWeight = length((UV - center) / max(radius, 0.0001));
    return (1.0 - step(1.0, lenghtWeight)) * faceCenterReady;
}

void main() {
    vec2 UV = textureCoordinate;
    // 读取原图 alpha，保持 inputImageTexture 处于实际使用状态。
    vec4 sourceColor = texture2D(inputImageTexture, UV);
    // 分别计算左右眼椭圆区域，并取较大权重合并成双眼遮罩。
    float leftWeight = getEyeWeight(UV, leftEyeCenter, leftEyeRadius);
    float rightWeight = getEyeWeight(UV, rightEyeCenter, rightEyeRadius);
    float bothEyeWeight = max(leftWeight,rightWeight);
    // 使用白色作为遮罩预览色，不表示实际妆容颜色。
    vec3 outputColor = mix(sourceColor.rgb, vec3(1.0), bothEyeWeight * 0.5);
    gl_FragColor = vec4(outputColor, sourceColor.a);
}
