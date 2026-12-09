export type Role = 'homeowner' | 'technician' | 'admin';

export interface User {
  id: string;
  phone: string;
  name: string;
  role: Role;
  bio: string;
  address: string;
  avatar_url: string;
  sms_enabled: boolean;
  sms_number: string;
  sms_gateway: string;
  password_hash: string;
  created_at: string;
}

export type SafeUser = Omit<User, 'password_hash'> & { has_password: boolean };

export interface PublicProfile {
  id: string;
  name: string;
  role: Role;
  bio: string;
  address: string;
  avatar_url: string;
  created_at: string;
  technician?: (Technician & { reviews: any[] }) | null;
}

export interface AuthUser {
  id: string;
  phone: string;
  role: Role;
}

export interface Technician {
  user_id: string;
  skills: string[];
  bio: string;
  address: string;
  lat: number | null;
  lng: number | null;
  verification_status: 'unverified' | 'pending' | 'verified';
  credentials: any;
  is_available: boolean;
  rating: number;
  completed_jobs: number;
}

export interface RequestMedia {
  id: string;
  request_id: string;
  kind: 'photo' | 'video';
  url: string;
  mime: string;
  size_bytes: number;
  duration_sec: number;
  sort_order: number;
}

export interface ServiceRequest {
  id: string;
  homeowner_id: string;
  homeowner_name?: string;
  homeowner_avatar_url?: string;
  category: string;
  title: string;
  description: string;
  address: string;
  lat: number | null;
  lng: number | null;
  budget_min: string | null;
  budget_max: string | null;
  needs_inspection: boolean;
  photo_url: string;
  photo_urls: string[];
  videos: RequestMedia[];
  video_url: string;
  video_mime: string;
  video_size_bytes: number;
  video_duration_sec: number;
  comment_count?: number;
  status: string;
  created_at: string;
  updated_at: string;
}

export interface RequestComment {
  id: string;
  request_id: string;
  technician_id: string;
  body: string;
  created_at: string;
  name: string;
  avatar_url: string;
  rating: number;
  completed_jobs: number;
  verification_status: string;
  is_available: boolean;
  skills: string[];
  bio: string;
  address: string;
}

export interface TechnicianSummary {
  user_id: string;
  name: string;
  avatar_url: string;
  rating: number;
  completed_jobs: number;
  verification_status: string;
  is_available: boolean;
  skills: string[];
  bio: string;
  address: string;
}

export interface Bid {
  id: string;
  request_id: string;
  technician_id: string;
  amount: string;
  note: string;
  kind: 'quote' | 'inspection';
  status: string;
  valid_until: string | null;
  created_at: string;
  technician?: TechnicianSummary | null;
}

export interface Inspection {
  id: string;
  request_id: string;
  bid_id: string | null;
  technician_id: string;
  scheduled_at: string | null;
  notes: string;
  final_amount: string | null;
  status: string;
}

export interface Job {
  id: string;
  request_id: string;
  bid_id: string;
  homeowner_id: string;
  technician_id: string;
  amount: string;
  status: string;
}
