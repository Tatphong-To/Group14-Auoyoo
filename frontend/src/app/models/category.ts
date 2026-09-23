export interface Category {
  name: string;
  icon?: string;
  count?: number;
  categoryKey?: string;
  children?: Category[];
  expanded?: boolean;
  loadingBrands?: boolean;
  checked?: boolean;
}
