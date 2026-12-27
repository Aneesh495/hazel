(ns hazel.math.bracelet
  "Exact binary finite dihedral orbit counts, not stochastic data.")

(defn- choose [n k]
  (if (or (neg? k) (> k n)) 0N
    (reduce (fn [a j] (quot (*' a (- (inc n) j)) j))
            1N (range 1 (inc (min k (- n k)))))))

(defn- gcd [a b]
  (if (zero? b) a (recur b (mod a b))))

(defn- reflection-fixed [pairs singles k]
  (reduce +' 0N
          (for [j (range (inc singles))
                :when (and (>= k j) (even? (- k j)))]
            (*' (choose singles j) (choose pairs (quot (- k j) 2))))))

(defn binary-orbit-counts [n k]
  (when-not (and (integer? n) (<= 1 n 60) (integer? k) (<= 0 k n))
    (throw (ex-info "Expected bounded binary content" {})))
  (let [rotation (reduce +' 0N
                         (for [i (range n)
                               :let [cycles (gcd n i) length (quot n cycles)]
                               :when (zero? (mod k length))]
                           (choose cycles (quot k length))))
        reflection (if (odd? n)
                     (*' n (reflection-fixed (quot n 2) 1 k))
                     (*' (quot n 2)
                         (+' (reflection-fixed (quot n 2) 0 k)
                             (reflection-fixed (dec (quot n 2)) 2 k))))]
    {:rotation-fixed-sum rotation :reflection-fixed-sum reflection
     :necklaces (quot rotation n) :bracelets (quot (+' rotation reflection) (* 2 n))}))
