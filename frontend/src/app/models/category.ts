export interface Category {
  id: number;
  name: string;
  parentId: number | null;
  icon?: string;
  expanded?: boolean; 
  children: Category[];
  count: number;
  checked?: boolean;
}
