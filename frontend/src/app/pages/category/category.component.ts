import { Component } from '@angular/core';
interface Category {
  name: string;
  image: string;
  slug: string;
}

interface Gadget {
  title: string;
  image: string;
  size: 'tall' | 'wide' | 'square';
  slug: string;
}

@Component({
  selector: 'app-category',
  imports: [],
  templateUrl: './category.component.html',
  styleUrl: './category.component.css'
})
export class CategoryComponent {

}
