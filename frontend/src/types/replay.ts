export interface BattleData {
  raw?: string;
  teams?: Record<string, string[]>;
  teamDetails?: Record<string, { species: string; item: string | null }[]>;
  opponentPlayer?: string;
  userPlayer?: string;
  actualPicks?: Record<string, string[]>;
  teraEvents?: Record<string, { pokemon: string; type: string }[]>;
  megaEvents?: Record<string, { pokemon: string; megaForme: string }[]>;
  eloChanges?: Record<string, { before: number; after: number; change: number }>;
  bestOf3?: {
    gameNumber: number;
  };
}

export interface Replay {
  id: number;
  teamId: number;
  url: string;
  opponent: string;
  result: string | null;
  gameNumber: number | null;
  matchId: number | null;
  notes: string;
  reviewed: boolean;
  battleData: BattleData | null;
  battleLog: string | null;
  /** The log shows both sides' team sheets, so the engine can grade it (list views carry no log). */
  openTeamSheets?: boolean;
  createdAt: string;
  updatedAt: string;
}
