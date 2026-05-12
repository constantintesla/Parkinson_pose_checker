import {
  FaceDetector,
  FilesetResolver,
  PoseLandmarker,
  type FaceDetectorResult,
  type PoseLandmarkerResult,
} from "@mediapipe/tasks-vision";

const WASM =
  "https://cdn.jsdelivr.net/npm/@mediapipe/tasks-vision@0.10.21/wasm";

const POSE_MODEL =
  "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task";

const FACE_MODEL =
  "https://storage.googleapis.com/mediapipe-models/face_detector/blaze_face_short_range/float16/1/blaze_face_short_range.tflite";

let poseLandmarker: PoseLandmarker | null = null;
let faceDetector: FaceDetector | null = null;

export async function getPoseLandmarker(): Promise<PoseLandmarker> {
  if (poseLandmarker) return poseLandmarker;
  const vision = await FilesetResolver.forVisionTasks(WASM);
  poseLandmarker = await PoseLandmarker.createFromOptions(vision, {
    baseOptions: {
      modelAssetPath: POSE_MODEL,
      delegate: "CPU",
    },
    runningMode: "VIDEO",
    numPoses: 1,
  });
  return poseLandmarker;
}

export async function getFaceDetector(): Promise<FaceDetector> {
  if (faceDetector) return faceDetector;
  const vision = await FilesetResolver.forVisionTasks(WASM);
  faceDetector = await FaceDetector.createFromOptions(vision, {
    baseOptions: {
      modelAssetPath: FACE_MODEL,
      delegate: "CPU",
    },
    runningMode: "VIDEO",
    minDetectionConfidence: 0.5,
  });
  return faceDetector;
}

export function extractPoseLandmarks(
  result: PoseLandmarkerResult,
): NormalizedLandmark[] | null {
  const first = result.landmarks?.[0];
  return first && first.length ? first : null;
}

export function extractFaceBoxNorm(
  result: FaceDetectorResult,
  vw: number,
  vh: number,
): { left: number; top: number; right: number; bottom: number } | null {
  const det = result.detections?.[0];
  if (!det?.boundingBox) return null;
  const b = det.boundingBox as {
    originX: number;
    originY: number;
    width: number;
    height: number;
  };
  const left = b.originX / vw;
  const top = b.originY / vh;
  const right = (b.originX + b.width) / vw;
  const bottom = (b.originY + b.height) / vh;
  return { left, top, right, bottom };
}
