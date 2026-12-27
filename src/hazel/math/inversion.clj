(ns hazel.math.inversion
  "Exact uniform multiset inversion moments; abstract finite words only.")

(defn inversion-moments [counts]
  (when-not (and (vector? counts) (<= (count counts) 64)
                 (every? #(and (integer? %) (<= 0 % 1000000)) counts))
    (throw (ex-info "Expected bounded integer multiplicities" {})))
  (let [cs (mapv bigint counts)
        n (reduce +' 0 cs)
        degree (/ (- (*' n n) (reduce +' 0 (map #(*' % %) cs))) 2)
        f (fn [k] (*' k (dec k) (+ (*' 2 k) 5)))]
    {:maximum degree
     :mean (/ degree 2)
     :variance (/ (- (f n) (reduce +' 0 (map f cs))) 72)}))
