export type Artist = {
  id: string;
  name: string;
  browseId?: string;
  url?: string;
  addedAt?: number;
  updatedAt?: number;
};

export type ArtistInput = {
  name: string;
  browseId?: string;
  url?: string;
};
