package com.itproject.backend.service;

import com.itproject.backend.dto.BrandDto;
import com.itproject.backend.dto.CategoryTreeDto;
import com.itproject.backend.entity.CategoryMenu;
import com.itproject.backend.repository.CategoryMenuRepository;
import com.itproject.backend.repository.ProductRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * เมนูหมวดหมู่ของหน้า /category (ตาราง category_menu) — แยกจาก category_group ที่ AI แนะนำสินค้าใช้
 * หมวดที่ยังไม่มีสินค้า (เช่น แท็บเล็ต) ถูกซ่อนจาก tree/sitemap และแสดงเองเมื่อมีสินค้าเข้ามา
 */
@Service
public class CategoryService {

    /** แบรนด์ที่ร้านไม่ได้ระบุ — แสดงท้ายรายชื่อเสมอ (frontend แสดงเป็น "ไม่ระบุแบรนด์") */
    public static final String UNKNOWN_BRAND = "Unknown";

    private final CategoryMenuRepository categoryMenuRepository;
    private final ProductRepository productRepository;

    public CategoryService(CategoryMenuRepository categoryMenuRepository, ProductRepository productRepository) {
        this.categoryMenuRepository = categoryMenuRepository;
        this.productRepository = productRepository;
    }

    public List<CategoryTreeDto> getCategoryTree() {
        List<CategoryMenu> all = categoryMenuRepository.findAllByOrderBySortOrderAscIdAsc();

        Map<String, Long> countsByCategory = productRepository.countByCategory().stream()
                .collect(Collectors.toMap(ProductRepository.CategoryCount::getCategory,
                        ProductRepository.CategoryCount::getCount));

        Map<Long, List<CategoryMenu>> childrenByParentId = all.stream()
                .filter(g -> g.getParentId() != null)
                .collect(Collectors.groupingBy(CategoryMenu::getParentId));

        return all.stream()
                .filter(g -> g.getParentId() == null)
                .map(root -> toDto(root, childrenByParentId, countsByCategory))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /** แบรนด์ในหมวด (category_key คั่นด้วย ,) เรียงตามจำนวนสินค้ามาก -> น้อย, "Unknown" ไว้ท้ายสุด */
    public List<BrandDto> getBrandsForCategory(String categoryKey) {
        List<String> categories = splitCategoryKey(categoryKey);
        return productRepository.countBrandsByCategories(categories).stream()
                .map(b -> new BrandDto(b.getBrand(), b.getCount()))
                .sorted(Comparator.comparing((BrandDto b) -> UNKNOWN_BRAND.equalsIgnoreCase(b.getBrand()))
                        .thenComparing(BrandDto::getCount, Comparator.reverseOrder())
                        .thenComparing(BrandDto::getBrand, String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.toList());
    }

    /** หมวดในเมนูที่สินค้าหมวดหนึ่งอยู่: key = category_key ของเมนู (เช่น "Headphone,Speaker"), label = ชื่อเมนู */
    public record MenuGroup(String key, String label) {
    }

    /** products.category -> หมวดในเมนู (เช่น Headphone และ Speaker -> "อุปกรณ์เครื่องเสียง") ใช้รวมกราฟหน้า /history */
    public Map<String, MenuGroup> menuGroupsByProductCategory() {
        Map<String, MenuGroup> groups = new HashMap<>();
        for (CategoryMenu menu : categoryMenuRepository.findAllByOrderBySortOrderAscIdAsc()) {
            if (menu.getCategoryKey() == null || menu.getCategoryKey().isBlank()) {
                continue;
            }
            MenuGroup group = new MenuGroup(menu.getCategoryKey(), menu.getName());
            for (String key : splitCategoryKey(menu.getCategoryKey())) {
                groups.putIfAbsent(key, group);
            }
        }
        return groups;
    }

    /** หมวดไม่มีสินค้า (และไม่มีหมวดย่อยที่มีสินค้า) -> null = ซ่อน */
    private CategoryTreeDto toDto(CategoryMenu node, Map<Long, List<CategoryMenu>> childrenByParentId,
                                   Map<String, Long> countsByCategory) {
        List<CategoryTreeDto> children = childrenByParentId.getOrDefault(node.getId(), List.of()).stream()
                .map(child -> toDto(child, childrenByParentId, countsByCategory))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        long count;
        if (node.getCategoryKey() != null && !node.getCategoryKey().isBlank()) {
            count = splitCategoryKey(node.getCategoryKey()).stream()
                    .mapToLong(key -> countsByCategory.getOrDefault(key, 0L))
                    .sum();
        } else {
            count = children.stream().mapToLong(CategoryTreeDto::getCount).sum();
        }
        if (count == 0) {
            return null;
        }
        String slug = node.getSlug() != null && !node.getSlug().isBlank() ? node.getSlug() : slugOf(node.getCategoryKey());
        return new CategoryTreeDto(node.getName(), node.getIcon(), count, node.getCategoryKey(), slug, children);
    }

    /**
     * slug สำรองจาก category_key ตัวแรก (ใช้เมื่อแถวในเมนูไม่ได้ตั้ง slug): "Computer Hardware" -> "computer-hardware",
     * "Computer Set,Computer / PC" -> "computer-set"; ไม่มี key -> null
     * frontend ใช้กฎเดียวกันพาลิงก์เก่าที่เป็นชื่อหมวดย่อย (เช่น /category/speaker) ไปยังหมวดในเมนูที่รวมหมวดนั้นไว้
     */
    public static String slugOf(String categoryKey) {
        if (categoryKey == null || categoryKey.isBlank()) {
            return null;
        }
        String first = categoryKey.split(",")[0].trim().toLowerCase(Locale.ROOT);
        // ขีดติดกันถูกยุบเหลือตัวเดียวแล้ว -> ตัดขีดหัว/ท้ายได้อย่างละตัว
        String slug = first.replaceAll("[^a-z0-9]+", "-").replaceFirst("^-", "").replaceFirst("-$", "");
        return slug.isEmpty() ? null : slug;
    }

    private List<String> splitCategoryKey(String categoryKey) {
        List<String> result = new ArrayList<>();
        for (String key : categoryKey.split(",")) {
            String trimmed = key.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }
}
