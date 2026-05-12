export type FramingDetectorKind = "pose" | "face" | "pose_hands";
export type PoseFramingProfile = "full_body" | "torso_sit" | "feet_lower";
export type HandFramingMode =
  | "either_wrist"
  | "close_wrist"
  | "single_dominant_wrist";

export interface FramingTestSpec {
  id: string;
  title: string;
  detector: FramingDetectorKind;
  hint: string;
  poseProfile?: PoseFramingProfile;
  handMode?: HandFramingMode;
  minPoseLikelihood?: number;
  margin?: number;
  minFaceRelativeSize?: number;
  maxFaceRelativeSize?: number;
}

export type PlacementSignal = "bad" | "adjusting" | "ok";

export interface PlacementResult {
  signal: PlacementSignal;
  confidence01: number;
  detailMessage: string;
}

export interface NormPoint {
  x: number;
  y: number;
}
